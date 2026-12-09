package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Compara comprovantes autenticados pelo chamador. Não grava marcos nem autoriza abertura. */
public final class ControleReconciliacaoSegurancaTenant {

    private ControleReconciliacaoSegurancaTenant() {
    }

    public static boolean podeConfirmar(Marco reservado, Marco ancorado, Evidencia evidencia) {
        return reservado != null && ancorado != null && evidencia != null
                && reservado.equals(ancorado)
                && reservado.tenant() == evidencia.tenant()
                && reservado.operacao() == evidencia.operacao()
                && reservado.revisao() == evidencia.revisao()
                && reservado.ancora().equals(evidencia.ancora())
                && reservado.geracao() == evidencia.geracaoDestino()
                && evidencia.geracaoDestino() > evidencia.geracaoBackup()
                && reservado.ultimaSequencia() == evidencia.sequenciaAplicada()
                && evidencia.sequenciaBackup() <= evidencia.sequenciaAplicada()
                && evidencia.cobertura().containsAll(EnumSet.allOf(Categoria.class))
                && evidencia.revisoesVinculo() != null
                && evidencia.revisoesVinculo().semRegressao()
                && evidencia.intencoesPendentes() == 0
                && evidencia.emissaoBloqueada();
    }

    public record Marco(long tenant, long operacao, long revisao, long geracao, long ultimaSequencia, UUID ancora) {
        public Marco {
            if (tenant <= 0 || operacao <= 0 || revisao <= 0 || geracao <= 0 || ultimaSequencia < 0 || ancora == null) {
                throw new IllegalArgumentException("Marco de seguranca invalido.");
            }
        }
    }

    public record Evidencia(long tenant, long operacao, long revisao, long geracaoBackup, long geracaoDestino,
            long sequenciaBackup, long sequenciaAplicada, UUID ancora, String artefatoSha256,
            long localizacaoDestino, UUID instanciaDestino, Set<Categoria> cobertura,
            long intencoesPendentes, boolean emissaoBloqueada, RevisoesVinculo revisoesVinculo) {
        public Evidencia {
            if (tenant <= 0 || operacao <= 0 || revisao <= 0 || geracaoBackup < 0 || geracaoDestino <= 0
                    || sequenciaBackup < 0 || sequenciaAplicada < 0 || ancora == null || intencoesPendentes < 0
                    || artefatoSha256 == null || !artefatoSha256.matches("[0-9a-f]{64}")
                    || localizacaoDestino <= 0 || instanciaDestino == null) {
                throw new IllegalArgumentException("Evidencia de seguranca invalida.");
            }
            cobertura = Set.copyOf(cobertura);
        }
    }

    /** Os pisos devem vir de fonte autenticada fora do backup recuperado. */
    public record RevisoesVinculo(Map<IdentidadeVinculo, Long> pisosAutenticados,
            Map<IdentidadeVinculo, Long> observadasNoDestino) {
        public RevisoesVinculo {
            pisosAutenticados = Map.copyOf(pisosAutenticados);
            observadasNoDestino = Map.copyOf(observadasNoDestino);
            if (pisosAutenticados.values().stream().anyMatch(revisao -> revisao <= 0)
                    || observadasNoDestino.values().stream().anyMatch(revisao -> revisao <= 0)) {
                throw new IllegalArgumentException("Revisao de vinculo invalida.");
            }
        }

        boolean semRegressao() {
            return pisosAutenticados.entrySet().stream().allMatch(piso ->
                    observadasNoDestino.getOrDefault(piso.getKey(), 0L) >= piso.getValue());
        }
    }

    public record IdentidadePerfil(DiarioRevogacaoTenant.Tipo tipo, long id, long organizacao) {
        public IdentidadePerfil {
            if ((tipo != DiarioRevogacaoTenant.Tipo.PERFIL && tipo != DiarioRevogacaoTenant.Tipo.USUARIO_PERFIL
                    && tipo != DiarioRevogacaoTenant.Tipo.PERFIL_PERMISSAO) || id <= 0 || organizacao <= 0) {
                throw new IllegalArgumentException("Identidade do piso de perfil invalida.");
            }
        }
    }

    /** A origem desses dados deve ser autenticada e associada ao marco antes da comparação. */
    public static java.util.Optional<Map<IdentidadePerfil, Long>> pisosDePerfil(
            DiarioRevogacaoTenant.Evento evento, long organizacao, Long revisaoPai) {
        if (evento == null || organizacao <= 0 || evento.revisao() == Long.MAX_VALUE
                || !com.empresa.erp.domain.acesso.perfil.service.IntencaoRevogacaoPerfil.escopoCorresponde(evento, organizacao)) {
            return java.util.Optional.empty();
        }
        long pisoAlvo = evento.revisao() + 1;
        return switch (evento.tipo()) {
            case PERFIL -> revisaoPai != null ? java.util.Optional.empty()
                    : java.util.Optional.of(Map.of(new IdentidadePerfil(evento.tipo(), evento.alvo(), organizacao), pisoAlvo));
            case USUARIO_PERFIL, PERFIL_PERMISSAO -> revisaoPai == null || revisaoPai <= 0
                    ? java.util.Optional.empty()
                    : java.util.Optional.of(Map.of(
                            new IdentidadePerfil(evento.tipo(), evento.alvo(), organizacao), pisoAlvo,
                            new IdentidadePerfil(DiarioRevogacaoTenant.Tipo.PERFIL, evento.relacionado(), organizacao), revisaoPai));
            default -> java.util.Optional.empty();
        };
    }

    public static boolean pisosDePerfilConferem(Map<IdentidadePerfil, Long> pisosDoDiario,
            Map<IdentidadePerfil, Long> pisosAutenticados, Map<IdentidadePerfil, Long> revisoesAutenticadas,
            Map<IdentidadePerfil, Long> revisoesDoDestino) {
        return pisosDoDiario != null && pisosDoDiario.equals(pisosAutenticados)
                && revisoesDoDestino != null && revisoesDoDestino.equals(revisoesAutenticadas)
                && pisosDoDiario.keySet().equals(revisoesDoDestino.keySet())
                && pisosDoDiario.entrySet().stream().allMatch(piso -> piso.getKey() != null
                        && piso.getValue() != null && piso.getValue() > 0
                        && revisoesDoDestino.get(piso.getKey()) != null
                        && revisoesDoDestino.get(piso.getKey()) >= piso.getValue());
    }

    public record IdentidadeVinculo(long vinculo, long usuario, long organizacao) {
        public IdentidadeVinculo {
            if (vinculo <= 0 || usuario <= 0 || organizacao <= 0) {
                throw new IllegalArgumentException("Identidade de vinculo invalida.");
            }
        }
    }

    public enum Categoria {
        USUARIOS, SESSOES, PERFIS, PERMISSOES, VINCULOS_ORGANIZACIONAIS, CREDENCIAIS, IDENTIDADES_EXTERNAS
    }
}
