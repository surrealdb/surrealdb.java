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

	private static final java.util.regex.Pattern ISO = java.util.regex.Pattern.compile(
			"P(?:(-?\\d{1,10})Y)?(?:(-?\\d{1,10})M)?(?:(-?\\d{1,10})D)?(?:T(?:(-?\\d{1,10})H)?(?:(-?\\d{1,10})M)?(?:(-?)(\\d{1,19})(?:\\.(\\d{1,6}))?S)?)?");

	/**
	 * Parses the ISO 8601 text of {@link #toString()}, which is also what SurrealDB
	 * prints for an interval: <code>P[nY][nM][nD][T[nH][nM][n[.f]S]]</code> with at
	 * least one part. Every part may carry its own leading minus sign, the seconds
	 * may have up to six fractional digits (microseconds), and a year is twelve
	 * months. <code>parse(x.toString())</code> equals <code>x</code>. Nothing else
	 * is accepted: no weeks, no plus signs, no lower case, and no more than 10
	 * digits in a year, month, day, hour or minute part and 19 in the seconds, so a
	 * very long input fails at once.
	 *
	 * @throws IllegalArgumentException
	 *             if the text is not of that form or a part does not fit
	 */
	public static Interval parse(final CharSequence text) {
		if (text == null) {
			throw new IllegalArgumentException("The interval text is null");
		}
		final java.util.regex.Matcher m = ISO.matcher(text);
		if (!m.matches() || text.length() == 1 || text.charAt(text.length() - 1) == 'T') {
			throw new IllegalArgumentException(
					"Not an ISO 8601 interval as SurrealDB prints it: '" + shorten(text) + "'");
		}
		final java.math.BigInteger months = big(m.group(1)).multiply(java.math.BigInteger.valueOf(12))
				.add(big(m.group(2)));
		final java.math.BigInteger days = big(m.group(3));
		final java.math.BigInteger seconds = big(m.group(7) == null ? null : m.group(6) + m.group(7))
				.multiply(java.math.BigInteger.valueOf(1_000_000));
		final String fraction = m.group(8) == null ? "" : (m.group(8) + "00000").substring(0, 6);
		final java.math.BigInteger micros = big(m.group(4)).multiply(java.math.BigInteger.valueOf(3_600_000_000L))
				.add(big(m.group(5)).multiply(java.math.BigInteger.valueOf(60_000_000)))
				.add(seconds.add(fraction.isEmpty()
						? java.math.BigInteger.ZERO
						: new java.math.BigInteger((m.group(6).isEmpty() ? "" : "-") + fraction)));
		if (months.bitLength() > 31 || days.bitLength() > 31 || micros.bitLength() > 63) {
			throw new IllegalArgumentException("A part of the interval '" + shorten(text) + "' is out of range");
		}
		return new Interval(months.intValue(), days.intValue(), micros.longValue());
	}

	// The text for an error message: a very long input is not echoed in full.
	private static String shorten(final CharSequence text) {
		return text.length() <= 60
				? text.toString()
				: text.subSequence(0, 40) + "... (" + text.length() + " characters)";
	}

	private static java.math.BigInteger big(final String digits) {
		return digits == null || digits.isEmpty() ? java.math.BigInteger.ZERO : new java.math.BigInteger(digits);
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
	 * years). Call {@link Period#normalized()} to fold them: a {@code Period} field
	 * of a POJO is read that way, so {@code P14M3D} reads back as {@code P1Y2M3D}.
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
