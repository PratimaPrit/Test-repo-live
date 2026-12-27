package com.tomato.fulfillment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface OrderEventRepository extends JpaRepository<OrderEvent, UUID> {}
