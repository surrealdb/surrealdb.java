package com.surrealdb;

import java.time.Duration;
import java.time.Period;

/**
 * A SurrealDB 4.0 <code>interval</code>: a span of calendar months, calendar
 * days and microseconds, kept apart because a month or a day has no fixed
 * length.
 * <p>
 * Instances are immutable. Each part is signed and independent of the others:
 * <code>-1 month 2 days</code> has months {@code -1} and days {@code 2}.
 * Nothing is normalised, so {@code new Interval(0, 30, 0)} and
 * {@code new Interval(1, 0, 0)} are different values here, even though
 * SurrealDB compares them as equal (it counts a month as 30 days). Use
 * {@link #equals(java.lang.Object)} for an identical interval, not an
 * equivalent one.
 */
public final class Interval {

	private final int months;
	private final int days;
	private final long micros;

	/**
	 * @param months
	 *            the calendar months, which may be negative
	 * @param days
	 *            the calendar days, which may be negative
	 * @param micros
	 *            the microseconds, which may be negative
	 */
	public Interval(final int months, final int days, final long micros) {
		this.months = months;
		this.days = days;
		this.micros = micros;
	}

	/**
	 * Same as {@link #Interval(int, int, long)}.
	 */
	public static Interval of(final int months, final int days, final long micros) {
		return new Interval(months, days, micros);
	}

	public int getMonths() {
		return months;
	}

	public int getDays() {
		return days;
	}

	public long getMicros() {
		return micros;
	}

	/**
	 * The months and days as a {@link Period} (the months are not folded into
	 * years).
	 */
	public Period toPeriod() {
		return Period.of(0, months, days);
	}

	/**
	 * The microseconds as a {@link Duration}, which may be negative. The months and
	 * days are not part of it.
	 */
	public Duration toDuration() {
		return Duration.of(micros, java.time.temporal.ChronoUnit.MICROS);
	}

	@Override
	public boolean equals(final java.lang.Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof Interval)) {
			return false;
		}
		final Interval other = (Interval) o;
		return months == other.months && days == other.days && micros == other.micros;
	}

	@Override
	public int hashCode() {
		int h = months;
		h = 31 * h + days;
		h = 31 * h + Long.hashCode(micros);
		return h;
	}

	/**
	 * The ISO 8601 text SurrealDB prints, such as <code>P1Y2M3DT4H5M6.5S</code>.
	 * Signs apply to the part they precede (<code>P-1M2DT-3H</code>), and an empty
	 * interval is <code>PT0S</code>.
	 */
	@Override
	public String toString() {
		final StringBuilder out = new StringBuilder("P");
		final int years = months / 12;
		final int mons = months % 12;
		if (years != 0) {
			out.append(years).append('Y');
		}
		if (mons != 0) {
			out.append(mons).append('M');
		}
		if (days != 0) {
			out.append(days).append('D');
		}
		if (micros != 0) {
			out.append('T');
			final String sign = micros < 0 ? "-" : "";
			// -Long.MIN_VALUE overflows back to itself, which read as unsigned is the
			// right magnitude, so the arithmetic below is unsigned.
			final long unsignedAbs = micros < 0 ? -micros : micros;
			final long hours = Long.divideUnsigned(unsignedAbs, 3_600_000_000L);
			final long rest = Long.remainderUnsigned(unsignedAbs, 3_600_000_000L);
			final long mins = rest / 60_000_000L;
			final long secs = rest % 60_000_000L / 1_000_000L;
			final long frac = rest % 1_000_000L;
			if (hours != 0) {
				out.append(sign).append(Long.toUnsignedString(hours)).append('H');
			}
			if (mins != 0) {
				out.append(sign).append(mins).append('M');
			}
			if (secs != 0 || frac != 0) {
				out.append(sign).append(secs);
				if (frac != 0) {
					String digits = String.format("%06d", frac);
					int end = digits.length();
					while (end > 0 && digits.charAt(end - 1) == '0') {
						end--;
					}
					out.append('.').append(digits, 0, end);
				}
				out.append('S');
			}
		}
		if (out.length() == 1) {
			out.append("T0S");
		}
		return out.toString();
	}
}
