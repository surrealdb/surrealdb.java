package com.surrealdb;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public class ValueMut extends Native {

	private ValueMut(long ptr) {
		super(ptr);
	}

	private static native long newNone();

	private static native long newNull();

	private static native long newString(String s);

	private static native long newBoolean(boolean b);

	private static native long newDouble(double d);

	private static native long newLong(long l);

	private static native long newI8(int i);

	private static native long newU8(int i);

	private static native long newI16(int i);

	private static native long newU16(int i);

	private static native long newI32(int i);

	private static native long newU32(long l);

	private static native long newU64(long bits);

	private static native long newF16(float f);

	private static native long newF32(float f);

	private static native long newDecimal(String s);

	private static native long newBigDecimal(String s);

	private static native long newDuration(long seconds, int nanos);

	private static native long newDate(long epochDay);

	private static native long newTime(long nanoOfDay);

	private static native long newTimestamp(long seconds, long nanos);

	private static native long newInterval(int months, int days, long micros);

	private static native long newDatetime(long seconds, long nanos);

	private static native long newUuid(String s);

	private static native long newId(long ptr);

	private static native long newRecordId(long ptr);

	private static native long newGeometry(long ptr);

	private static native long newArray(long ptr);

	private static native long newArrayOf(long[] ptrs);

	private static native long newSetOf(long[] ptrs);

	private static native long newObject(long ptr);

	private static native long newObjectOf(long[] ptrs);

	private static native long newFile(String bucket, String key);

	private static native long newTable(String name);

	private native long copy(long ptr);

	public static ValueMut createNone() {
		return new ValueMut(newNone());
	}

	public static ValueMut createNull() {
		return new ValueMut(newNull());
	}

	public static ValueMut createString(String s) {
		return new ValueMut(newString(s));
	}

	public static ValueMut createBoolean(boolean b) {
		return new ValueMut(newBoolean(b));
	}

	public static ValueMut createDouble(double d) {
		return new ValueMut(newDouble(d));
	}

	public static ValueMut createLong(long l) {
		return new ValueMut(newLong(l));
	}

	// Sized numbers (SurrealDB 4.0).
	//
	// createLong, createDouble and the boxing done by ValueBuilder keep producing
	// <code>int</code> (i64) and <code>float</code> (f64), whatever the Java type,
	// so that schemas and 3.x servers behave as before. The factories below are
	// the explicit opt-in to a sized kind. Sized kinds only exist on SurrealDB 4.0.
	// The embedded engine keeps them end to end. Over a remote connection the SDK
	// writes plain CBOR, which has no form for them, so it sends a sized value
	// bound
	// as a variable widened (sized integers as int, floats as float, a u64 above
	// Long.MAX_VALUE as a decimal), so there a TYPE i8
	// (etc.) schema field is what makes the stored kind sized. Results coming back
	// from a remote 4.0 server keep their kind.

	private static final long U32_MAX = 0xFFFFFFFFL;
	private static final int U64_BITS = 64;
	private static final float F16_OVERFLOW = 65520f;

	/**
	 * Creates an 8-bit signed integer (<code>i8</code>).
	 */
	public static ValueMut createI8(byte b) {
		return new ValueMut(newI8(b));
	}

	/**
	 * Creates an 8-bit unsigned integer (<code>u8</code>).
	 *
	 * @param i
	 *            the value, from 0 to 255.
	 * @throws IllegalArgumentException
	 *             if the value is outside 0..255.
	 */
	public static ValueMut createU8(int i) {
		if (i < 0 || i > 0xFF) {
			throw new IllegalArgumentException("u8 value out of range (0..255): " + i);
		}
		return new ValueMut(newU8(i));
	}

	/**
	 * Creates a 16-bit signed integer (<code>i16</code>).
	 */
	public static ValueMut createI16(short s) {
		return new ValueMut(newI16(s));
	}

	/**
	 * Creates a 16-bit unsigned integer (<code>u16</code>).
	 *
	 * @param i
	 *            the value, from 0 to 65535.
	 * @throws IllegalArgumentException
	 *             if the value is outside 0..65535.
	 */
	public static ValueMut createU16(int i) {
		if (i < 0 || i > 0xFFFF) {
			throw new IllegalArgumentException("u16 value out of range (0..65535): " + i);
		}
		return new ValueMut(newU16(i));
	}

	/**
	 * Creates a 32-bit signed integer (<code>i32</code>).
	 */
	public static ValueMut createI32(int i) {
		return new ValueMut(newI32(i));
	}

	/**
	 * Creates a 32-bit unsigned integer (<code>u32</code>).
	 *
	 * @param l
	 *            the value, from 0 to 4294967295.
	 * @throws IllegalArgumentException
	 *             if the value is outside 0..4294967295.
	 */
	public static ValueMut createU32(long l) {
		if (l < 0 || l > U32_MAX) {
			throw new IllegalArgumentException("u32 value out of range (0..4294967295): " + l);
		}
		return new ValueMut(newU32(l));
	}

	/**
	 * Creates a 64-bit unsigned integer (<code>u64</code>) from a non-negative
	 * <code>long</code>. Use {@link #createU64(BigInteger)} for values above
	 * {@link Long#MAX_VALUE}.
	 *
	 * @throws IllegalArgumentException
	 *             if the value is negative.
	 */
	public static ValueMut createU64(long l) {
		if (l < 0) {
			throw new IllegalArgumentException("u64 value out of range (0..18446744073709551615): " + l);
		}
		return new ValueMut(newU64(l));
	}

	/**
	 * Creates a 64-bit unsigned integer (<code>u64</code>).
	 *
	 * @param i
	 *            the value, from 0 to 18446744073709551615.
	 * @throws IllegalArgumentException
	 *             if the value is outside 0..2^64-1.
	 */
	public static ValueMut createU64(BigInteger i) {
		if (i.signum() < 0 || i.bitLength() > U64_BITS) {
			throw new IllegalArgumentException("u64 value out of range (0..18446744073709551615): " + i);
		}
		// For a value in range, the low 64 bits are the unsigned value.
		return new ValueMut(newU64(i.longValue()));
	}

	/**
	 * Creates a 32-bit IEEE 754 floating-point number (<code>f32</code>).
	 */
	public static ValueMut createF32(float f) {
		return new ValueMut(newF32(f));
	}

	/**
	 * Creates a 16-bit IEEE 754 floating-point number (<code>f16</code>). The value
	 * is rounded to the nearest representable half-precision number.
	 *
	 * @throws IllegalArgumentException
	 *             if a finite value is too large for <code>f16</code> (magnitude of
	 *             65520 or more, which would round to infinity). NaN and infinities
	 *             are kept.
	 */
	public static ValueMut createF16(float f) {
		if (!Float.isNaN(f) && !Float.isInfinite(f) && Math.abs(f) >= F16_OVERFLOW) {
			throw new IllegalArgumentException("f16 value out of range (max magnitude 65504): " + f);
		}
		return new ValueMut(newF16(f));
	}

	// The limits of the fixed-precision decimal kind: a 96-bit mantissa and a scale
	// of at most 28.
	// Its magnitude stays below 10^29, which is what the exponent checks below rely
	// on.
	private static final int DECIMAL_MAX_SCALE = 28;
	private static final int DECIMAL_MAX_ADJUSTED_EXPONENT = 28;
	private static final int DECIMAL_MIN_ADJUSTED_EXPONENT = -29;

	// The limits of the arbitrary-precision kind in the SurrealDB 4.0 engine:
	// 147455
	// significant digits (131072 before the decimal point and 16383 after), an
	// exponent of at most that magnitude, and a scale of at most twice that.
	static final int BIGDECIMAL_MAX_DIGITS = 131_072 + 16_383;
	static final long BIGDECIMAL_MAX_EXPONENT = BIGDECIMAL_MAX_DIGITS;
	static final long BIGDECIMAL_MAX_SCALE = 2L * BIGDECIMAL_MAX_DIGITS;

	/**
	 * Creates a <code>decimal</code>, the fixed-precision kind (a 96-bit mantissa
	 * and a scale of up to 28), exactly as driver 2.2.0 did: digits beyond a scale
	 * of 28 are rounded, so <code>1/3</code> at 34 digits is stored with 28.
	 * <p>
	 * Use {@link #createBigDecimalKind(BigDecimal)} to keep a value that does not
	 * fit, with arbitrary precision (SurrealDB 4.0).
	 *
	 * @throws SurrealException
	 *             if the value does not fit a <code>decimal</code> (it is 10^29 or
	 *             more, or has more than 96 bits of mantissa); the message points
	 *             to {@link #createBigDecimalKind(BigDecimal)}
	 */
	public static ValueMut createBigDecimal(BigDecimal d) {
		final String text = decimalText(d);
		try {
			return new ValueMut(newDecimal(text));
		} catch (SurrealException e) {
			throw new SurrealException(
					"The number " + abbreviate(d) + " does not fit a SurrealDB decimal (at most 96 bits"
							+ " of mantissa and a scale of 28): " + e.getMessage()
							+ ". Use ValueMut.createBigDecimalKind to write it as a bigdecimal (SurrealDB 4.0)",
					e);
		}
	}

	// The text handed to the decimal parser. BigDecimal.toString() is what driver
	// 2.2.0
	// passed, but it can use an exponent, which the parser refuses, and expanding
	// an
	// exponent in Java costs memory proportional to it. So the exponent is expanded
	// only
	// when the value is a plausible decimal, and the others fail or round to zero
	// up front.
	private static String decimalText(BigDecimal d) {
		final String text = d.toString();
		if (text.indexOf('E') < 0) {
			return text;
		}
		final long adjusted = (long) d.precision() - d.scale() - 1;
		if (d.signum() == 0 || adjusted < DECIMAL_MIN_ADJUSTED_EXPONENT) {
			// Below 10^-29 the 28 digits of a decimal round it to zero.
			return "0";
		}
		if (adjusted > DECIMAL_MAX_ADJUSTED_EXPONENT) {
			throw new SurrealException("The number " + abbreviate(d)
					+ " does not fit a SurrealDB decimal (it is 10^29 or more). Use ValueMut.createBigDecimalKind to"
					+ " write it as a bigdecimal (SurrealDB 4.0)");
		}
		return d.toPlainString();
	}

	private static String abbreviate(BigDecimal d) {
		final String text = d.toString();
		return text.length() <= 60
				? text
				: text.substring(0, 30) + "..." + text.substring(text.length() - 20) + " (" + text.length()
						+ " characters)";
	}

	/**
	 * Creates a <code>bigdecimal</code>, the arbitrary-precision kind of SurrealDB
	 * 4.0: the exact value is kept, up to the engine's limits of 147455 significant
	 * digits and a scale of 294910. Plain Java <code>BigDecimal</code> values are
	 * written as <code>decimal</code> by {@link #createBigDecimal(BigDecimal)}, as
	 * in driver 2.x; this factory is the explicit opt-in to the new kind, like
	 * {@link #createU64(BigInteger)} is for <code>u64</code>.
	 * <p>
	 * A SurrealDB 3.x server has no <code>bigdecimal</code> kind. Over a remote
	 * connection the value is sent as a string (the digits are exact): cast it with
	 * <code>&lt;bigdecimal&gt; $name</code> in the query. A
	 * <code>TYPE decimal</code> field does not accept this kind.
	 *
	 * @throws IllegalArgumentException
	 *             if the value has more significant digits or a larger scale than
	 *             the engine accepts, or expands to more digits. This is checked on
	 *             the precision and scale alone, so a value such as
	 *             <code>1E+100000000</code> is refused at once.
	 */
	public static ValueMut createBigDecimalKind(BigDecimal d) {
		checkBigDecimalLimits(d);
		try {
			// An exponent is read without expanding it, so bigDecimalText() keeps it when
			// the engine accepts it.
			return new ValueMut(newBigDecimal(bigDecimalText(d)));
		} catch (SurrealException e) {
			throw new IllegalArgumentException(e.getMessage(), e);
		}
	}

	/**
	 * Checks a value against the limits of the engine's arbitrary-precision kind
	 * without expanding it.
	 *
	 * @throws IllegalArgumentException
	 *             if the value is over a limit
	 */
	static void checkBigDecimalLimits(BigDecimal d) {
		// The rule of the engine's BigDecimal::from_str, applied to the value and not
		// to
		// one spelling of it (the engine reads 0.000...1 where it refuses 1E-294910):
		// at most MAX_DIGITS significant digits, a scale of at most MAX_SCALE, and, for
		// a
		// negative scale, the digits of the expanded integer within MAX_DIGITS as well.
		// A zero has no digits, and the engine stores it with a scale of 0 when the
		// scale is negative.
		final long precision = d.precision();
		final long scale = d.scale();
		final boolean zero = d.signum() == 0;
		if (scale > BIGDECIMAL_MAX_SCALE || (!zero && precision > BIGDECIMAL_MAX_DIGITS)
				|| (!zero && scale < 0 && precision - scale > BIGDECIMAL_MAX_DIGITS)) {
			throw new IllegalArgumentException("The number " + abbreviate(d) + " is beyond the limits of a SurrealDB"
					+ " bigdecimal (at most " + BIGDECIMAL_MAX_DIGITS + " significant digits and a scale of at most "
					+ BIGDECIMAL_MAX_SCALE + ")");
		}
	}

	// The text the engine reads for a value that passed checkBigDecimalLimits: the
	// scientific form of toString() when its exponent is within the engine's
	// exponent limit, otherwise the plain digits (at most a few hundred thousand
	// characters, since the scale is limited), or "0" for a zero with a negative
	// scale.
	static String bigDecimalText(BigDecimal d) {
		if (d.signum() == 0 && d.scale() < 0) {
			return "0";
		}
		final long adjusted = (long) d.precision() - d.scale() - 1;
		if (Math.abs(adjusted) > BIGDECIMAL_MAX_EXPONENT) {
			return d.toPlainString();
		}
		return d.toString();
	}

	/**
	 * Creates a duration value with full nanosecond precision.
	 *
	 * @param d
	 *            the duration; SurrealDB durations are unsigned
	 * @return a new duration value
	 * @throws SurrealException
	 *             if {@code d} is negative
	 */
	public static ValueMut createDuration(Duration d) {
		return new ValueMut(newDuration(d.getSeconds(), d.getNano()));
	}

	public static ValueMut createDatetime(Instant i) {
		return new ValueMut(newDatetime(i.getEpochSecond(), i.getNano()));
	}

	public static ValueMut createDatetime(ZonedDateTime d) {
		return createDatetime(d.toInstant());
	}

	public static ValueMut createDatetime(OffsetDateTime d) {
		return createDatetime(d.toInstant());
	}

	/**
	 * Creates a SurrealDB datetime from a local date-time by interpreting it as
	 * UTC.
	 * <p>
	 * Prefer {@link Instant}, {@link OffsetDateTime}, or {@link ZonedDateTime} when
	 * the source value represents an absolute point in time or carries zone/offset
	 * information.
	 */
	public static ValueMut createDatetime(LocalDateTime d) {
		return createDatetime(d.toInstant(ZoneOffset.UTC));
	}

	/**
	 * Creates a SurrealDB datetime from a {@link java.util.Date}.
	 * <p>
	 * {@code java.sql.Timestamp} keeps its nanosecond precision.
	 * {@code java.sql.Date} and {@code java.sql.Time} do not support
	 * {@link java.util.Date#toInstant()}; they are converted through their
	 * epoch-millisecond value instead.
	 */
	public static ValueMut createDatetime(java.util.Date d) {
		try {
			return createDatetime(d.toInstant());
		} catch (UnsupportedOperationException e) {
			// java.sql.Date and java.sql.Time refuse toInstant()
			return createDatetime(Instant.ofEpochMilli(d.getTime()));
		}
	}

	/**
	 * Creates a SurrealDB 4.0 <code>date</code> (a calendar day with no time or
	 * zone). Needs SurrealDB 4.0.
	 *
	 * @throws IllegalArgumentException
	 *             if the date is outside the range SurrealDB supports (about years
	 *             -262143 to 262142) or is the first or last day of that range,
	 *             which SurrealDB uses for <code>-infinity</code> and
	 *             <code>infinity</code>
	 */
	public static ValueMut createDate(LocalDate d) {
		try {
			return new ValueMut(newDate(d.toEpochDay()));
		} catch (SurrealException e) {
			throw new IllegalArgumentException(e.getMessage(), e);
		}
	}

	/**
	 * Creates a SurrealDB 4.0 <code>time</code> (a time of day with no date or
	 * zone), with nanosecond precision. Needs SurrealDB 4.0.
	 */
	public static ValueMut createTime(LocalTime t) {
		return new ValueMut(newTime(t.toNanoOfDay()));
	}

	/**
	 * Creates a SurrealDB 4.0 <code>timestamp</code> (a date and time with no zone)
	 * from the local date-time as it is, with nanosecond precision. Needs SurrealDB
	 * 4.0.
	 * <p>
	 * A {@link LocalDateTime} written through a POJO, a {@link java.util.Map} or
	 * {@link #createDatetime(LocalDateTime)} stays a <code>datetime</code> (read as
	 * UTC); this method is the only way to write a <code>timestamp</code>.
	 *
	 * @throws IllegalArgumentException
	 *             if the value is outside the range SurrealDB supports or is the
	 *             first or last instant of that range, which SurrealDB uses for
	 *             <code>-infinity</code> and <code>infinity</code>
	 */
	public static ValueMut createTimestamp(LocalDateTime t) {
		try {
			return new ValueMut(newTimestamp(t.toEpochSecond(ZoneOffset.UTC), t.getNano()));
		} catch (SurrealException e) {
			throw new IllegalArgumentException(e.getMessage(), e);
		}
	}

	/**
	 * Creates a SurrealDB 4.0 <code>interval</code>. Needs SurrealDB 4.0.
	 */
	public static ValueMut createInterval(Interval i) {
		return new ValueMut(newInterval(i.getMonths(), i.getDays(), i.getMicros()));
	}

	public static ValueMut createUuid(UUID uuid) {
		return new ValueMut(newUuid(uuid.toString()));
	}

	public static ValueMut createId(Id id) {
		try {
			return new ValueMut(newId(id.getPtr()));
		} finally {
			reachabilityFence(id);
		}
	}

	public static ValueMut createRecordId(RecordId recordId) {
		try {
			return new ValueMut(newRecordId(recordId.getPtr()));
		} finally {
			reachabilityFence(recordId);
		}
	}

	public static ValueMut createGeometry(Geometry geometry) {
		try {
			return new ValueMut(newGeometry(geometry.getPtr()));
		} finally {
			reachabilityFence(geometry);
		}
	}

	public static ValueMut createArray(Array array) {
		try {
			return new ValueMut(newArray(array.getPtr()));
		} finally {
			reachabilityFence(array);
		}
	}

	public static ValueMut createArray(List<ValueMut> values) {
		// The native side takes ownership of the values.
		return new ValueMut(newArrayOf(takePtrs(values)));
	}

	/**
	 * Creates a set value: a sorted collection without duplicates, SurrealQL's
	 * {@code set} type. Elements are converted like query bindings, so a
	 * {@code ValueMut} element is copied and stays usable by the caller.
	 * <p>
	 * A {@link java.util.Set} passed as a binding or POJO field is still sent as an
	 * array, because a set does not coerce into an {@code array} field. Use this
	 * method where a SurrealQL set is wanted.
	 *
	 * @param elements
	 *            the elements of the set
	 * @return the set value
	 */
	public static ValueMut createSet(Collection<?> elements) {
		// A caller's ValueMut element is copied, not consumed.
		final List<ValueMut> values = ValueBuilder.convertElements(elements);
		try {
			// The native side takes ownership of the values.
			return new ValueMut(newSetOf(takePtrs(values)));
		} catch (Throwable t) {
			// Whatever was not handed over is still ours to free.
			ValueBuilder.freeAll(values);
			throw t;
		}
	}

	public static ValueMut createObject(Object object) {
		try {
			return new ValueMut(newObject(object.getPtr()));
		} finally {
			reachabilityFence(object);
		}
	}

	public static ValueMut createObject(List<EntryMut> entries) {
		// The native side takes ownership of the entries.
		return new ValueMut(newObjectOf(takePtrs(entries)));
	}

	public static ValueMut createFile(String bucket, String key) {
		return new ValueMut(newFile(bucket, key));
	}

	public static ValueMut createTable(String name) {
		return new ValueMut(newTable(name));
	}

	/**
	 * Returns an independent copy of this value, owned by the caller. Unlike
	 * {@link #createArray(List)} and {@code EntryMut.newEntry}, this value is left
	 * valid and reusable.
	 */
	ValueMut copy() {
		return new ValueMut(copy(getPtr()));
	}

	@Override
	final native String toString(long ptr);

	@Override
	final native int hashCode(long ptr);

	@Override
	final native boolean equals(long ptr1, long ptr2);

	private static native void deleteInstance(long ptr);

	@Override
	final NativeCleaner.Deleter deleter() {
		return ValueMut::deleteInstance;
	}
}
