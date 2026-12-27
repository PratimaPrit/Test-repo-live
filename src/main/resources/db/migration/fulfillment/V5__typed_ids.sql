-- The saved answers show IDs the old way, without their prefix.
delete from fulfillment.idempotent_requests;

-- Orders are no longer taken back from a rider.
delete from fulfillment.assignments where status = 'REVOKED';
