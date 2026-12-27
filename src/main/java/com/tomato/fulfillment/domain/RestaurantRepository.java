package com.tomato.fulfillment.domain;

import java.util.*;
import org.springframework.data.jpa.repository.*;

interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {}
