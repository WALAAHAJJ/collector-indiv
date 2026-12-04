package com.collector.collection.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Active les tâches planifiées (rapprochement des paiements). Désactivable : app.reconciliation.enabled=false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
