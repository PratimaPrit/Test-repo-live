package com.tomato.payment.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.*;

interface PaymentRepository extends JpaRepository<Payment, UUID> {}
