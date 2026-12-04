package com.surrealdb;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Boxes raw Java values into {@link ValueMut} instances, used by factories like
 * {@link Array#of(java.lang.Object...)} and
 * {@link Id#from(java.lang.Object...)} to accept heterogeneous element lists.
 */
final class ValueBoxing {

	private ValueBoxing() {
	}

	/**
	 * Boxes every element, then hands the boxed values over to the native side by
	 * taking their pointers. If boxing fails partway, the values already boxed are
	 * freed and the failure is rethrown, so nothing is left behind. Values that
	 * were already taken (a failure after the pointers were taken) are a no-op to
	 * free.
	 */
	static long[] boxAndTakePtrs(List<?> elements) {
		Objects.requireNonNull(elements, "elements");
		final List<ValueMut> muts = new ArrayList<>(elements.size());
		try {
			for (final java.lang.Object e : elements) {
				muts.add(box(e));
			}
			return Native.takePtrs(muts);
		} catch (Throwable t) {
			for (final ValueMut m : muts) {
				m.deleteInstance();
			}
			throw t;
		}
	}

	/**
	 * A BigInteger that fits a long is written as an int, like every other Java
	 * integer type. A larger one is written as a decimal, as driver 2.2.0 did,
	 * which holds up to 96 bits.
	 *
	 * @throws SurrealException
	 *             if the value has more than 96 bits; use
	 *             {@link ValueMut#createBigDecimalKind(BigDecimal)} for it
	 */
	static ValueMut boxBigInteger(BigInteger big) {
		if (big.bitLength() <= 63) {
			return ValueMut.createLong(big.longValue());
		}
		if (big.bitLength() > 100) {
			// Refuse before converting a huge value to text
			throw new SurrealException("The integer of " + big.bitLength()
					+ " bits does not fit a SurrealDB decimal (at most 96 bits). Use ValueMut.createBigDecimalKind"
					+ " to write it as a bigdecimal (SurrealDB 4.0)");
		}
		return ValueMut.createBigDecimal(new BigDecimal(big));
	}

	/**
	 * A Period is written as an interval of its months (years count as twelve) and
	 * days, with no microseconds.
	 *
	 * @throws IllegalArgumentException
	 *             if the months overflow an int
	 */
	static ValueMut boxPeriod(Period p) {
		final long months = p.getYears() * 12L + p.getMonths();
		if (months != (int) months) {
			throw new IllegalArgumentException("The period " + p + " has too many months for a SurrealDB interval");
		}
		return ValueMut.createInterval(new Interval((int) months, p.getDays(), 0L));
	}

	static ValueMut box(java.lang.Object e) {
		if (e == null) {
			return ValueMut.createNull();
		}
		if (e instanceof ValueMut) {
			// Like in a List or a Map, the caller's value is copied and stays usable.
			return ((ValueMut) e).copy();
		}
		if (e instanceof String) {
			return ValueMut.createString((String) e);
		}
		if (e instanceof Long) {
			return ValueMut.createLong((Long) e);
		}
		if (e instanceof Integer) {
			return ValueMut.createLong(((Integer) e).longValue());
		}
		if (e instanceof Short) {
			return ValueMut.createLong(((Short) e).longValue());
		}
		if (e instanceof Byte) {
			return ValueMut.createLong(((Byte) e).longValue());
		}
		if (e instanceof Boolean) {
			return ValueMut.createBoolean((Boolean) e);
		}
		if (e instanceof Double) {
			return ValueMut.createDouble((Double) e);
		}
		if (e instanceof Float) {
			return ValueMut.createDouble(((Float) e).doubleValue());
		}
		if (e instanceof BigDecimal) {
			return ValueMut.createBigDecimal((BigDecimal) e);
		}
		if (e instanceof BigInteger) {
			return boxBigInteger((BigInteger) e);
		}
		if (e instanceof UUID) {
			return ValueMut.createUuid((UUID) e);
		}
		if (e instanceof Duration) {
			return ValueMut.createDuration((Duration) e);
		}
		if (e instanceof LocalDate) {
			return ValueMut.createDate((LocalDate) e);
		}
		if (e instanceof LocalTime) {
			return ValueMut.createTime((LocalTime) e);
		}
		if (e instanceof Interval) {
			return ValueMut.createInterval((Interval) e);
		}
		if (e instanceof Period) {
			return boxPeriod((Period) e);
		}
		if (e instanceof Instant) {
			return ValueMut.createDatetime((Instant) e);
		}
		if (e instanceof ZonedDateTime) {
			return ValueMut.createDatetime((ZonedDateTime) e);
		}
		if (e instanceof OffsetDateTime) {
			return ValueMut.createDatetime((OffsetDateTime) e);
		}
		if (e instanceof LocalDateTime) {
			return ValueMut.createDatetime((LocalDateTime) e);
		}
		if (e instanceof java.util.Date) {
			return ValueMut.createDatetime((java.util.Date) e);
		}
		if (e instanceof Array) {
			return ValueMut.createArray((Array) e);
		}
		if (e instanceof Id) {
			return ValueMut.createId((Id) e);
		}
		if (e instanceof RecordId) {
			return ValueMut.createRecordId((RecordId) e);
		}
		if (e instanceof com.surrealdb.Object) {
			return ValueMut.createObject((com.surrealdb.Object) e);
		}
		if (e instanceof Geometry) {
			return ValueMut.createGeometry((Geometry) e);
		}
		throw new IllegalArgumentException("unsupported element type " + e.getClass().getName());
	}
}
