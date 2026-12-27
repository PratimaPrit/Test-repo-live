package com.tomato.fulfillment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {
    List<MenuItem> findByRestaurantIdOrderById(UUID restaurantId);

    Optional<MenuItem> findByIdAndRestaurantId(UUID id, UUID restaurantId);
}
