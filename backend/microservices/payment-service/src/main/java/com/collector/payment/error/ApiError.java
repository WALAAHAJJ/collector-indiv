package com.collector.payment.error;

/** Corps JSON d'une erreur : le code HTTP, son libellé et le message destiné à l'utilisateur. */
public record ApiError(int status, String error, String message) {
}
