import unittest
from simulator import step, validate_workload, validate_assignment, is_replayed_location, is_repeated_status

class InvariantTests(unittest.TestCase):
    def test_only_ambiguous_location_retries_tolerate_stale_sequence(self):
        args = ('POST', '/api/riders/rider-id/location', {'session_id': 'unique', 'sequence': 3},
                409, {'error': {'code': 'STALE_LOCATION'}})
        self.assertTrue(is_replayed_location(*args, True))
        self.assertFalse(is_replayed_location(*args, False))
        self.assertFalse(is_replayed_location('POST', '/api/orders/id/status', *args[2:], True))
        self.assertFalse(is_replayed_location('POST', args[1], {}, *args[3:], True))
        self.assertFalse(is_replayed_location(*args[:4], {'error': {'code': 'ASSIGNMENT_CONFLICT'}}, True))

    def test_only_ambiguous_status_retries_tolerate_a_repeat(self):
        args = ('POST', '/api/orders/id/status', 409, {'error': {'message': 'The order is already READY.'}})
        self.assertTrue(is_repeated_status(*args, True))
        self.assertFalse(is_repeated_status(*args, False))
        self.assertFalse(is_repeated_status(*args[:3], {'error': {'message': 'Transition is not legal.'}}, True))

    def test_riders_move_step_by_step_and_stop_at_the_target(self):
        start, target = {'lat': 12.97, 'lng': 77.59}, {'lat': 12.973, 'lng': 77.594}
        position, moved = step(start, target, 100)
        self.assertEqual(100, moved)
        self.assertTrue(start['lat'] < position['lat'] < target['lat'])
        rest, last = step(position, target, 10_000)
        self.assertEqual(target, rest)
        self.assertAlmostEqual(step(start, target, 10_000)[1], moved + last, delta=.1)
        self.assertEqual((target, 0), step(target, target, 100))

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
