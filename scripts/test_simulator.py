import unittest
from simulator import validate_workload, validate_assignment, is_replayed_location

class InvariantTests(unittest.TestCase):
    def test_only_ambiguous_location_retries_tolerate_stale_sequence(self):
        args = ('POST', '/api/riders/rider-id/location', {'session_id': 'unique', 'sequence': 3},
                409, {'error': {'code': 'STALE_LOCATION'}})
        self.assertTrue(is_replayed_location(*args, True))
        self.assertFalse(is_replayed_location(*args, False))
        self.assertFalse(is_replayed_location('POST', '/api/orders/id/status', *args[2:], True))
        self.assertFalse(is_replayed_location('POST', args[1], {}, *args[3:], True))
        self.assertFalse(is_replayed_location(*args[:4], {'error': {'code': 'ASSIGNMENT_CONFLICT'}}, True))

    def test_capacity_and_record_counts(self):
        validate_workload(dict(capacity=2, reserved=1, assigned=1, pending_offers=1, active_assignments=1))
        with self.assertRaises(AssertionError):
            validate_workload(dict(capacity=2, reserved=1, assigned=2, pending_offers=1, active_assignments=2))
        with self.assertRaises(AssertionError):
            validate_workload(dict(capacity=2, reserved=0, assigned=1, pending_offers=0, active_assignments=0))

    def test_repeated_assignments_are_detected_even_after_completion(self):
        validate_assignment(dict(active_assignments=0, total_assignments=1))
        with self.assertRaises(AssertionError):
            validate_assignment(dict(active_assignments=1, total_assignments=2))

if __name__ == '__main__':
    unittest.main()
