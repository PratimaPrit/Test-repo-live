package com.tomato.payment.domain;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs payment work in the background. */
@Component
class PaymentJobs {
    private final RefundService refundService;

    PaymentJobs(RefundService refundService) {
        this.refundService = refundService;
    }

    @Scheduled(fixedDelay = 5000)
    void refunds() {
        refundService.payPending();
    }
}
