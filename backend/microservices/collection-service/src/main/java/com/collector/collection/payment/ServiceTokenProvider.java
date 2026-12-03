package com.collector.collection.payment;

/** Fournit le jeton avec lequel collection-service s'identifie auprès de payment-service. */
@FunctionalInterface
public interface ServiceTokenProvider {

    /**
     * @throws PaymentUnavailableException si le jeton n'a pas pu être obtenu
     */
    String token();
}
