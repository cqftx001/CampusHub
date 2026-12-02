package com.campushub.order.domain;

/** Why a reservation was cancelled. */
public enum CancelReason {

    BUYER,   // buyer cancelled
    SELLER,  // seller cancelled
    TIMEOUT  // nobody acted before expires_at; cancelled by the expiry job

}
