package com.smartgarden.backend.util;

import java.time.Instant;
import java.time.LocalDate;

public record DateRange(LocalDate from, LocalDate to, int days, Instant start, Instant end) {
}
