package com.empresa.erp.core.tenant.conexao;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import software.amazon.awssdk.services.ecs.EcsClient;
import software.amazon.awssdk.services.ecs.model.ContainerOverride;
import software.amazon.awssdk.services.ecs.model.KeyValuePair;
import software.amazon.awssdk.services.ecs.model.RunTaskRequest;
import software.amazon.awssdk.services.ecs.model.TaskOverride;

/** Enfileira uma tarefa por despacho; a aceitação do ECS não é um recibo de restauração. */
public final class ExecutorRestauracaoEcsTenant {
    private final EcsClient ecs;
    private final RunTaskRequest modelo;
    private final String container;

    public ExecutorRestauracaoEcsTenant(EcsClient ecs, RunTaskRequest modelo, String container) {
        this.ecs = Objects.requireNonNull(ecs);
        this.modelo = Objects.requireNonNull(modelo);
        this.container = Objects.requireNonNull(container);
        if (modelo.cluster() == null || modelo.cluster().isBlank() || modelo.taskDefinition() == null
                || !modelo.taskDefinition().matches("arn:[^:]+:ecs:[^:]+:[0-9]{12}:task-definition/[^:]+:[0-9]+")
                || modelo.overrides() != null || container.isBlank() || modelo.networkConfiguration() == null
                || modelo.networkConfiguration().awsvpcConfiguration() == null
                || modelo.networkConfiguration().awsvpcConfiguration().assignPublicIp()
                    != software.amazon.awssdk.services.ecs.model.AssignPublicIp.DISABLED) {
            throw new IllegalArgumentException("Configuracao de restauracao ECS invalida.");
        }
    }

    public void despachar(UUID despacho, BooleanSupplier vigente) {
        Objects.requireNonNull(despacho);
        if (!vigente.getAsBoolean()) {
            return;
        }
        String token = despacho.toString();
        var ambiente = KeyValuePair.builder().name("DPT_RESTAURACAO_DESPACHO").value(token).build();
        var ajustes = TaskOverride.builder()
                .containerOverrides(ContainerOverride.builder().name(container).environment(ambiente).build())
                .build();
        ecs.runTask(modelo.toBuilder().count(1).clientToken(token).startedBy(token).overrides(ajustes).build());
    }
}
