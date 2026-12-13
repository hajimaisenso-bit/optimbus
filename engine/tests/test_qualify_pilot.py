import pytest

from simulation.qualify_pilot import match_service_stops


def test_ordered_native_matching_preserves_repeated_occurrences_and_reports_gaps():
    planned = [("trip", 0, "A"), ("trip", 1, "B"), ("trip", 2, "A"), ("trip", 3, "C")]
    assert match_service_stops(planned, ["A", "B", "A", "C"]) == [0, 1, 2, 3]
    assert match_service_stops(planned, ["B", "A", "C"]) == [1, 2, 3]
    with pytest.raises(ValueError, match="ambiguous"):
        match_service_stops(planned, ["A", "C"])
    with pytest.raises(ValueError, match="out-of-order"):
        match_service_stops(planned, ["C", "B"])
