package com.tomato.fulfillment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface IdempotentRequestRepository extends JpaRepository<IdempotentRequest, IdempotentRequest.Key> {}
