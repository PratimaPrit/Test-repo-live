-- A rider's own capacity is the limit; V1 also capped every rider at two orders.
ALTER TABLE riders DROP CONSTRAINT riders_check;
ALTER TABLE riders ADD CONSTRAINT riders_within_capacity CHECK(reserved>=0 AND assigned>=0 AND reserved+assigned<=capacity);
