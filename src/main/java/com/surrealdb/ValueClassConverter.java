package com.surrealdb;

import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

class ValueClassConverter<T> {

	// Reflective access to record APIs (JDK 16+), looked up once. The library is
	// compiled with --release 8, so we cannot reference Class.isRecord(),
	// Class.getRecordComponents() or java.lang.reflect.RecordComponent directly.
	private static final Method IS_RECORD;
	private static final Method GET_RECORD_COMPONENTS;
	private static final Method RC_GET_NAME;
	private static final Method RC_GET_TYPE;
	private static final Method RC_GET_GENERIC_TYPE;

	static {
		Method isRecord = null;
		Method getRecordComponents = null;
		Method rcGetName = null;
		Method rcGetType = null;
		Method rcGetGenericType = null;
		try {
			isRecord = Class.class.getMethod("isRecord");
			getRecordComponents = Class.class.getMethod("getRecordComponents");
			final Class<?> rcClass = Class.forName("java.lang.reflect.RecordComponent");
			rcGetName = rcClass.getMethod("getName");
			rcGetType = rcClass.getMethod("getType");
			rcGetGenericType = rcClass.getMethod("getGenericType");
		} catch (ReflectiveOperationException ignored) {
			// Pre-16 JVM: leave everything null and fall through to the POJO path.
		}
		IS_RECORD = isRecord;
		GET_RECORD_COMPONENTS = getRecordComponents;
		RC_GET_NAME = rcGetName;
		RC_GET_TYPE = rcGetType;
		RC_GET_GENERIC_TYPE = rcGetGenericType;
	}

	private final Class<T> clazz;

	ValueClassConverter(Class<T> clazz) {
		this.clazz = clazz;
	}

	private static boolean isRecord(Class<?> clazz) {
		if (IS_RECORD == null) {
			return false;
		}
		try {
			return (Boolean) IS_RECORD.invoke(clazz);
		} catch (ReflectiveOperationException e) {
			return false;
		}
	}

	private static java.lang.Object convertSingleValue(final Value value) {
		if (value.isNull())
			return null;
		if (value.isBoolean())
			return value.getBoolean();
		if (value.isDouble())
			return value.getDouble();
		if (value.isLong())
			return value.getLong();
		if (value.isBigInteger())
			return value.getBigInteger();
		if (value.isString())
			return value.getString();
		if (value.isRecordId())
			return value.getRecordId();
		if (value.isGeometry())
			return value.getGeometry();
		if (value.isBigDecimal())
			return value.getBigDecimal();
		if (value.isBytes())
			return value.getBytes();
		if (value.isUuid())
			return value.getUuid();
		if (value.isDuration())
			return value.getDuration();
		if (value.isDateTime())
			return value.getDateTime();
		if (value.isDate())
			return value.getDate();
		if (value.isTime())
			return value.getTime();
		if (value.isTimestamp())
			return value.getTimestamp();
		if (value.isInterval())
			return value.getInterval();
		throw new SurrealException("Unsupported value: " + value);
	}

	// Type-aware single-value conversion: returns the boxed Java object that
	// Field.set / Constructor.newInstance will auto-unbox into the target slot.
	private static java.lang.Object convertSingleValueTyped(final Value value, final Class<?> type) {
		if (value.isNull()) {
			return null;
		}
		if (value.isString()) {
			// A remote server stores a bound bigdecimal and a bound interval as a string,
			// so typed fields of those kinds accept the string form.
			if (type == BigDecimal.class || type == BigInteger.class) {
				final String text = value.getString();
				checkNumberText(text, type);
				final BigDecimal decimal;
				try {
					decimal = new BigDecimal(text);
				} catch (NumberFormatException e) {
					throw new SurrealException("The string '" + abbreviate(text)
							+ "' is not a number, so it does not fit in " + type.getName());
				}
				checkNumberLimits(decimal, type);
				if (type == BigDecimal.class) {
					return decimal;
				}
				return toBigIntegerChecked(decimal, type);
			}
			if (type == Interval.class || type == Period.class) {
				final String text = value.getString();
				final Interval interval;
				try {
					interval = Interval.parse(text);
				} catch (IllegalArgumentException e) {
					throw new SurrealException(
							"The string '" + abbreviate(text) + "' is not an interval: " + e.getMessage());
				}
				if (type == Interval.class) {
					return interval;
				}
				return periodOf(interval);
			}
		}
		if (value.isDuration() && type == LocalTime.class) {
			// A remote server stores a bound time as a duration since midnight.
			final Duration duration = value.getDuration();
			if (duration.isNegative() || duration.compareTo(Duration.ofDays(1)) >= 0) {
				throw new SurrealException("The duration " + duration
						+ " is not a time of day (it must be at least 0 and less than 24 hours)");
			}
			return LocalTime.ofNanoOfDay(duration.toNanos());
		}
		if (type == BigDecimal.class) {
			// Every numeric kind fills a BigDecimal field exactly (a decimal or bigdecimal
			// falls through to the generic branch below).
			if (value.isLong()) {
				return BigDecimal.valueOf(value.getLong());
			}
			if (value.isBigInteger()) {
				return new BigDecimal(value.getBigInteger());
			}
			if (value.isDouble()) {
				final double d = value.getDouble();
				if (Double.isNaN(d) || Double.isInfinite(d)) {
					throw new SurrealException("Value " + d + " does not fit in " + type.getName());
				}
				return BigDecimal.valueOf(d);
			}
		}
		// Sized numbers (SurrealDB 4.0) are read through the width-agnostic accessors:
		// every integer kind arrives as a long (or BigInteger above Long.MAX_VALUE) and
		// every floating-point kind as a double, then is narrowed or widened to the
		// declared Java type. Narrowing truncates, as it always did for int and short.
		if (value.isDouble()) {
			final double d = value.getDouble();
			if (type == Float.TYPE || type == Float.class) {
				// NaN and the infinities pass through; a finite double that rounds to an
				// infinity as a float does not fit (3.4028235e38 still rounds to the largest
				// float, as it always did).
				if (!Double.isInfinite(d) && Float.isInfinite((float) d)) {
					throw new SurrealException(
							"Value " + d + " does not fit in " + type.getName() + "; use a field of type double");
				}
				return (float) d;
			}
			return d;
		}
		if (value.isLong()) {
			final long l = value.getLong();
			if (type == Integer.TYPE || type == Integer.class) {
				if (l < Integer.MIN_VALUE || l > Integer.MAX_VALUE) {
					throw doesNotFit(l, type);
				}
				return (int) l;
			}
			if (type == Short.TYPE || type == Short.class) {
				if (l < Short.MIN_VALUE || l > Short.MAX_VALUE) {
					throw doesNotFit(l, type);
				}
				return (short) l;
			}
			if (type == Byte.TYPE || type == Byte.class) {
				if (l < Byte.MIN_VALUE || l > Byte.MAX_VALUE) {
					throw doesNotFit(l, type);
				}
				return (byte) l;
			}
			if (type == Float.TYPE || type == Float.class) {
				return (float) l;
			}
			if (type == Double.TYPE || type == Double.class) {
				return (double) l;
			}
			if (type == BigInteger.class) {
				return BigInteger.valueOf(l);
			}
			return l;
		}
		if (value.isBigInteger()) {
			// A u64 above Long.MAX_VALUE must not wrap into a negative long.
			final BigInteger big = value.getBigInteger();
			if (type == Float.TYPE || type == Float.class) {
				final float f = big.floatValue();
				if (Float.isInfinite(f)) {
					throw new SurrealException(
							"Value " + big + " does not fit in " + type.getName() + "; use a field of type double");
				}
				return f;
			}
			if (type == Double.TYPE || type == Double.class) {
				return big.doubleValue();
			}
			if (type == BigInteger.class || type.isAssignableFrom(BigInteger.class)) {
				return big;
			}
			throw new SurrealException("Value " + big + " does not fit in " + type.getName());
		}
		if (value.isBigDecimal() && type == BigInteger.class) {
			// A decimal holds a u64 above Long.MAX_VALUE on servers that widen it, and a
			// large BigInteger is written as a decimal. Only an integral value converts.
			return toBigIntegerChecked(value.getBigDecimal(), type);
		}
		if (value.isRecordId()) {
			if (type == Id.class) {
				final RecordId recordId = value.getRecordId();
				try {
					return recordId.getId();
				} finally {
					recordId.close();
				}
			}
			return value.getRecordId();
		}
		if (value.isDateTime()) {
			// Value.getDateTime() returns the datetime at UTC, so LocalDateTime
			// keeps the same interpretation as the write side (ValueMut).
			final ZonedDateTime dateTime = value.getDateTime();
			if (type == LocalDate.class) {
				// A remote server stores a bound date as the datetime at midnight UTC.
				if (!dateTime.toLocalTime().equals(LocalTime.MIDNIGHT)) {
					throw new SurrealException("The datetime " + dateTime + " has a time part, so it is not a date");
				}
				return dateTime.toLocalDate();
			}
			final java.lang.Object converted = dateTimeAs(dateTime, type);
			return converted != null ? converted : dateTime;
		}
		if (value.isTimestamp()) {
			// A timestamp has no zone: it is read as UTC, like a datetime and like the
			// write side.
			final LocalDateTime timestamp = value.getTimestamp();
			if (type == LocalDateTime.class) {
				return timestamp;
			}
			if (type == LocalDate.class) {
				// Like a datetime, a timestamp fills a date only at midnight.
				if (!timestamp.toLocalTime().equals(LocalTime.MIDNIGHT)) {
					throw new SurrealException("The timestamp " + timestamp + " has a time part, so it is not a date");
				}
				return timestamp.toLocalDate();
			}
			// The same zone as a datetime, so that equal instants are equal values.
			final java.lang.Object converted = dateTimeAs(timestamp.atZone(ZoneId.of("UTC")), type);
			if (converted != null) {
				return converted;
			}
		}
		if (value.isTime() && type == Duration.class) {
			// The duration since midnight.
			return Duration.ofNanos(value.getTime().toNanoOfDay());
		}
		if (value.isInterval() && type == Period.class) {
			return periodOf(value.getInterval());
		}
		return convertSingleValue(value);
	}

	// A point in time as the declared Java type, or null when the type is not one
	// of the date-time types.
	private static java.lang.Object dateTimeAs(final ZonedDateTime dateTime, final Class<?> type) {
		if (type == ZonedDateTime.class) {
			return dateTime;
		}
		if (type == Instant.class) {
			return dateTime.toInstant();
		}
		if (type == OffsetDateTime.class) {
			return dateTime.toOffsetDateTime();
		}
		if (type == LocalDateTime.class) {
			return dateTime.toLocalDateTime();
		}
		if (type == java.util.Date.class) {
			return java.util.Date.from(dateTime.toInstant());
		}
		// The java.sql types are matched by name first so that runtimes
		// without the java.sql module never load these classes.
		final String typeName = type.getName();
		if ("java.sql.Timestamp".equals(typeName)) {
			return java.sql.Timestamp.from(dateTime.toInstant());
		}
		if ("java.sql.Date".equals(typeName)) {
			return new java.sql.Date(dateTime.toInstant().toEpochMilli());
		}
		if ("java.sql.Time".equals(typeName)) {
			return new java.sql.Time(dateTime.toInstant().toEpochMilli());
		}
		return null;
	}

	// The room, beyond the longest positional text, for a sign, a decimal point and
	// an exponent such as E+147455.
	private static final int NUMBER_TEXT_SLACK = 32;

	// Refuses a string that cannot be a number within the engine's limits before
	// BigDecimal parses it: parsing takes time quadratic in the number of digits
	// (seconds for a few hundred thousand). A cheap scan counts the significant
	// digits, which are the real limit. The length is bounded by the longest
	// positional text of a value the engine accepts, a scale of 294910 (such as
	// 0.000...1, which a remote server sends back), plus a little room for the sign
	// and the point. Zeros before the first non-zero digit are not significant.
	private static void checkNumberText(final String text, final Class<?> type) {
		final int max = ValueMut.BIGDECIMAL_MAX_DIGITS;
		final int length = text.length();
		if (length > ValueMut.BIGDECIMAL_MAX_SCALE + NUMBER_TEXT_SLACK) {
			throw new SurrealException("The string of " + length + " characters is too long for a number: the engine "
					+ "accepts at most " + max + " significant digits and a scale of " + ValueMut.BIGDECIMAL_MAX_SCALE
					+ ", so it does not fit in " + type.getName());
		}
		int digits = 0;
		boolean leading = true;
		for (int i = 0; i < length; i++) {
			final char c = text.charAt(i);
			if (c == 'e' || c == 'E') {
				break;
			}
			// BigDecimal reads the digits of any script, so they are all counted.
			if (Character.isDigit(c)) {
				if (leading && Character.digit(c, 10) == 0) {
					continue;
				}
				leading = false;
				digits++;
			}
		}
		if (digits > max) {
			throw new SurrealException("The string has " + digits + " digits, more than the " + max
					+ " the engine accepts, so it does not fit in " + type.getName());
		}
	}

	private static String abbreviate(final String text) {
		return text.length() <= 60 ? text : text.substring(0, 40) + "... (" + text.length() + " characters)";
	}

	/**
	 * Refuses a number beyond the engine's limits (147455 digits and an exponent of
	 * the same size) before anything expands it: a value such as 1E+100000000 is
	 * cheap to hold but costs gigabytes to write out.
	 */
	private static void checkNumberLimits(final BigDecimal decimal, final Class<?> type) {
		try {
			ValueMut.checkBigDecimalLimits(decimal);
		} catch (IllegalArgumentException e) {
			throw new SurrealException(e.getMessage() + ", so it does not fit in " + type.getName());
		}
	}

	private static BigInteger toBigIntegerChecked(final BigDecimal decimal, final Class<?> type) {
		checkNumberLimits(decimal, type);
		try {
			return decimal.toBigIntegerExact();
		} catch (ArithmeticException e) {
			throw new SurrealException("Value " + abbreviate(decimal.toString())
					+ " is not an integer, so it does not fit in " + type.getName());
		}
	}

	private static SurrealException doesNotFit(final long value, final Class<?> type) {
		final boolean intTarget = type == Integer.TYPE || type == Integer.class;
		final boolean shortTarget = type == Short.TYPE || type == Short.class;
		final String holder;
		if (!shortTarget && !intTarget && value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
			holder = "short, int or long";
		} else if (!intTarget && value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
			holder = "int or long";
		} else {
			holder = "long";
		}
		return new SurrealException(
				"Value " + value + " does not fit in " + type.getName() + "; use a field of type " + holder);
	}

	private static Period periodOf(final Interval interval) {
		if (interval.getMicros() != 0) {
			throw new SurrealException("The interval " + interval
					+ " has a time part, which a java.time.Period cannot hold; read it as an Interval");
		}
		// Normalised, so that 14 months read back as 1 year and 2 months and a
		// Period of 1 year, 2 months and 3 days round-trips equal.
		return interval.toPeriod().normalized();
	}

	// The elements of a byte[] field, each read without expanding anything: a
	// number never needs more than a short text to be a byte, so a longer decimal
	// text (the engine prints 1e147000 in full) is refused before it is parsed.
	private static byte[] convertBytes(final Value value) {
		try (final Array array = value.isSet() ? value.getSet() : value.getArray();
				final ValueIterator elements = elements(array)) {
			final byte[] bytes = new byte[array.len()];
			int i = 0;
			while (elements.hasNext()) {
				try (final Value element = elements.next()) {
					final java.lang.Object e;
					if (element.isBigDecimal()) {
						final String text = element.bigDecimalText();
						if (text.length() > 64) {
							throw new SurrealException("Element " + i + " of the byte array is " + abbreviate(text)
									+ ", which is not a byte (it must be a whole number from -128 to 255)");
						}
						e = new BigDecimal(text);
					} else {
						e = convertSingleValue(element);
					}
					bytes[i] = byteOf(e, i);
					i++;
				}
			}
			return bytes;
		}
	}

	// An element of a byte[] field. The write side stores each byte as 0..255, so
	// that range is read back (200 is the byte -56), as is a signed -128..127. A
	// whole number of any kind is accepted (1.0 and 1dec are 1, as in 2.x); a
	// fraction or a value out of range is not.
	private static byte byteOf(final java.lang.Object e, final int index) {
		if (!(e instanceof Number)) {
			throw new SurrealException("Cannot convert " + (e == null ? "null" : e.getClass()) + " to byte");
		}
		BigDecimal whole = null;
		if (e instanceof Double || e instanceof Float) {
			final double d = ((Number) e).doubleValue();
			if (!Double.isNaN(d) && !Double.isInfinite(d) && d == Math.rint(d) && Math.abs(d) < 1e6) {
				whole = BigDecimal.valueOf((long) d);
			}
		} else if (e instanceof BigDecimal) {
			final BigDecimal decimal = (BigDecimal) e;
			// The magnitude is tested first from the precision and scale alone, so a huge
			// exponent or a very long run of digits is never expanded or stripped.
			if (decimal.signum() == 0) {
				whole = BigDecimal.ZERO;
			} else {
				final long integerDigits = (long) decimal.precision() - decimal.scale();
				if (integerDigits >= 1 && integerDigits <= 3 && decimal.precision() <= 64
						&& decimal.stripTrailingZeros().scale() <= 0) {
					whole = decimal;
				}
			}
		} else if (e instanceof BigInteger) {
			if (((BigInteger) e).bitLength() < 32) {
				whole = new BigDecimal((BigInteger) e);
			}
		} else {
			whole = BigDecimal.valueOf(((Number) e).longValue());
		}
		if (whole == null || whole.compareTo(BigDecimal.valueOf(Byte.MIN_VALUE)) < 0
				|| whole.compareTo(BigDecimal.valueOf(255)) > 0) {
			throw new SurrealException("Element " + index + " of the byte array is " + e
					+ ", which is not a byte (it must be a whole number from -128 to 255)");
		}
		return (byte) whole.intValue();
	}

	// Convert a Value into the Java object suitable for the given declared type.
	// Used by both the POJO field-setting path and the record canonical-constructor
	// path.
	private static java.lang.Object convertValueToType(final Value value, final Class<?> type, final Type genericType)
			throws ReflectiveOperationException {
		if (Value.class.equals(type)) {
			return value;
		}
		if (type == byte[].class && (value.isArray() || value.isSet())) {
			return convertBytes(value);
		}
		if (value.isArray() || value.isSet()) {
			// An Optional<List<X>> or Optional<Set<X>> holds the collection: its elements
			// are typed by the argument of the collection, not by the Optional's.
			final boolean optional = Optional.class.equals(type);
			final Type collectionGeneric = optional ? firstTypeArgument(genericType) : genericType;
			final Class<?> collectionType = optional ? rawType(collectionGeneric) : type;
			final Class<?> elementType = firstTypeArgumentRaw(collectionGeneric);
			final Type elementGenericType = firstTypeArgument(collectionGeneric);
			final List<java.lang.Object> list = convertArray(value, elementType, elementGenericType);
			if (collectionType != null && Set.class.isAssignableFrom(collectionType)) {
				final Set<java.lang.Object> set = newSet(collectionType, list);
				return optional ? Optional.of(set) : set;
			}
			if (Optional.class.equals(type)) {
				return Optional.of(list);
			}
			return list;
		}
		if (value.isObject()) {
			if (Map.class.isAssignableFrom(type)) {
				final Class<?> valueType = secondTypeArgumentRaw(genericType);
				if (valueType == null) {
					throw new SurrealException("Unsupported map type for: " + genericType);
				}
				final Map<String, java.lang.Object> map = new HashMap<>();
				try (final Object object = value.getObject(); final EntryIterator entries = entries(object)) {
					while (entries.hasNext()) {
						try (final Entry mapEntry = entries.next(); final Value entryValue = mapEntry.getValue()) {
							// todo - array support inside maps
							if (entryValue.isObject()) {
								map.put(mapEntry.getKey(), convertObject(valueType, entryValue));
							} else {
								map.put(mapEntry.getKey(),
										convertScalar(entryValue, valueType, secondTypeArgument(genericType)));
							}
						}
					}
				}
				return map;
			}
			if (Optional.class.equals(type)) {
				final Class<?> innerType = firstTypeArgumentRaw(genericType);
				if (innerType == null) {
					throw new SurrealException("Unsupported Optional type for: " + genericType);
				}
				return Optional.of(convertObject(innerType, value));
			}
			return convertObject(type, value);
		}
		// scalar value
		if (Optional.class.equals(type)) {
			final Class<?> innerType = firstTypeArgumentRaw(genericType);
			final java.lang.Object converted = convertScalar(value, innerType, firstTypeArgument(genericType));
			return converted == null ? Optional.empty() : Optional.of(converted);
		}
		return convertSingleValueTyped(value, type);
	}

	private static java.lang.Object convertArrayElement(final Value value, final Class<?> elementType,
			final Type elementGenericType) throws ReflectiveOperationException {
		if (value.isObject()) {
			if (elementType == null) {
				throw new SurrealException("Unsupported element type for array");
			}
			return convertObject(elementType, value);
		}
		if (value.isArray() || value.isSet()) {
			// A nested collection is converted to the collection type declared for the
			// element (List<Set<T>>, Set<Set<T>>, List<List<Pojo>>), with the generic
			// type of that element, not of the outer collection.
			if (elementType == null || Value.class.equals(elementType)) {
				return convertArray(value, elementType, elementGenericType);
			}
			return convertValueToType(value, elementType, elementGenericType);
		}
		return convertScalar(value, elementType, elementGenericType);
	}

	// A scalar collection element or map value is read as the declared type, so a
	// List<BigInteger>, Set<LocalDate> or Map<String, BigDecimal> holds those types
	// whatever form a server stores them in. Without a specific declared type (no
	// type argument, Object, Value or a type variable) the stored kind decides.
	private static java.lang.Object convertScalar(final Value value, final Class<?> declared,
			final Type declaredGeneric) {
		if (declared == null || declared == java.lang.Object.class || Value.class.equals(declared)) {
			return convertSingleValue(value);
		}
		if (Optional.class.equals(declared)) {
			// An Optional<X> element or map value holds the element typed by X, and a
			// null is an empty Optional.
			final java.lang.Object inner = convertScalar(value, firstTypeArgumentRaw(declaredGeneric),
					firstTypeArgument(declaredGeneric));
			return inner == null ? Optional.empty() : Optional.of(inner);
		}
		final java.lang.Object converted = convertSingleValueTyped(value, declared);
		// What the conversion could not turn into the declared type is refused here,
		// not left to fail later as a ClassCastException when the collection is used.
		// A supertype (Number, Comparable, Serializable, Temporal...) accepts it.
		if (converted != null && !MethodType.methodType(declared).wrap().returnType().isInstance(converted)) {
			// A native wrapper made for the value is not handed on, so it is released.
			if (converted instanceof Native) {
				((Native) converted).close();
			}
			throw new SurrealException("Cannot read the " + kindOf(value) + " value " + abbreviate(value.toString())
					+ " as " + declared.getName());
		}
		return converted;
	}

	// Builds a set the declared type accepts: LinkedHashSet for Set/HashSet,
	// TreeSet for SortedSet/NavigableSet, or the declared class itself if it is
	// concrete.
	@SuppressWarnings("unchecked")
	private static Set<java.lang.Object> newSet(final Class<?> type, final List<java.lang.Object> elements)
			throws ReflectiveOperationException {
		final Set<java.lang.Object> set;
		if (type.isAssignableFrom(LinkedHashSet.class)) {
			set = new LinkedHashSet<>();
		} else if (type.isAssignableFrom(TreeSet.class)) {
			set = new TreeSet<>();
		} else if (!type.isInterface() && !Modifier.isAbstract(type.getModifiers())) {
			set = (Set<java.lang.Object>) type.getDeclaredConstructor().newInstance();
		} else {
			throw new SurrealException("Unsupported set type: " + type.getName());
		}
		set.addAll(elements);
		return set;
	}

	// The helpers below close every native wrapper they create once its data has
	// been copied into Java objects, so converting a result does not leave them
	// for the garbage collector. A wrapper is kept only when it becomes part of the
	// result: a Value field receives the Value itself, and RecordId, Id and
	// Geometry fields receive the wrappers created for them.

	// Converts the elements of an array or set value.
	private static List<java.lang.Object> convertArray(final Value value, final Class<?> elementType,
			final Type elementGenericType) throws ReflectiveOperationException {
		final List<java.lang.Object> list = new ArrayList<>();
		try (final Array array = value.isSet() ? value.getSet() : value.getArray();
				final ValueIterator elements = elements(array)) {
			while (elements.hasNext()) {
				try (final Value element = elements.next()) {
					list.add(convertArrayElement(element, elementType, elementGenericType));
				}
			}
		}
		return list;
	}

	private static <T> T convertObject(final Class<T> clazz, final Value value) throws ReflectiveOperationException {
		try (final Object object = value.getObject()) {
			return convert(clazz, object);
		}
	}

	private static ValueIterator elements(final Array array) {
		return (ValueIterator) array.iterator();
	}

	private static EntryIterator entries(final Object object) {
		return (EntryIterator) object.iterator();
	}

	private static Type firstTypeArgument(final Type genericType) {
		if (genericType instanceof ParameterizedType) {
			final Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
			if (args.length > 0) {
				return args[0];
			}
		}
		return null;
	}

	private static Class<?> firstTypeArgumentRaw(final Type genericType) {
		return rawType(firstTypeArgument(genericType));
	}

	private static Type secondTypeArgument(final Type genericType) {
		if (genericType instanceof ParameterizedType) {
			final Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
			if (args.length > 1) {
				return args[1];
			}
		}
		return null;
	}

	private static Class<?> secondTypeArgumentRaw(final Type genericType) {
		if (genericType instanceof ParameterizedType) {
			final Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
			if (args.length > 1) {
				return rawType(args[1]);
			}
		}
		return null;
	}

	private static Class<?> rawType(final Type type) {
		if (type instanceof Class) {
			return (Class<?>) type;
		}
		if (type instanceof ParameterizedType) {
			final Type raw = ((ParameterizedType) type).getRawType();
			if (raw instanceof Class) {
				return (Class<?>) raw;
			}
		}
		return null;
	}

	// The kind of a value, for an error message.
	private static String kindOf(final Value value) {
		if (value.isNull())
			return "null";
		if (value.isBoolean())
			return "boolean";
		if (value.isLong() || value.isBigInteger())
			return "integer";
		if (value.isDouble())
			return "float";
		if (value.isBigDecimal())
			return "decimal";
		if (value.isString())
			return "string";
		if (value.isRecordId())
			return "record id";
		if (value.isGeometry())
			return "geometry";
		if (value.isBytes())
			return "bytes";
		if (value.isUuid())
			return "uuid";
		if (value.isDuration())
			return "duration";
		if (value.isDateTime())
			return "datetime";
		if (value.isDate())
			return "date";
		if (value.isTime())
			return "time";
		if (value.isTimestamp())
			return "timestamp";
		if (value.isInterval())
			return "interval";
		if (value.isArray())
			return "array";
		if (value.isSet())
			return "set";
		if (value.isObject())
			return "object";
		return "unknown";
	}

	private static <T> T convert(Class<T> clazz, Object source) throws ReflectiveOperationException {
		if (isRecord(clazz)) {
			return convertRecord(clazz, source);
		}
		final T target = clazz.getConstructor().newInstance();
		initOptionalFields(clazz, target);
		final Map<String, Field> fields = SurrealFieldNames.inheritedFieldsBySurrealName(clazz);
		try (final EntryIterator entries = entries(source)) {
			while (entries.hasNext()) {
				try (final Entry entry = entries.next()) {
					final Field field = fields.get(entry.getKey());
					if (field == null) {
						// Safe to ignore: source has a key with no matching field.
						continue;
					}
					final Value value = entry.getValue();
					java.lang.Object converted = null;
					try {
						converted = convertValueToType(value, field.getType(), field.getGenericType());
						if (converted == null && field.getType().isPrimitive()) {
							// Leave primitive fields at their default value; setting null would throw.
							continue;
						}
						try {
							field.set(target, converted);
						} catch (IllegalArgumentException e) {
							throw new SurrealException("Cannot set the field '" + field.getName() + "' of type "
									+ field.getGenericType().getTypeName() + " from a " + kindOf(value) + " value ("
									+ (converted == null ? "null" : converted.getClass().getName()) + ")", e);
						}
					} finally {
						// A Value field keeps the value itself.
						if (converted != value) {
							value.close();
						}
					}
				}
			}
		}
		return target;
	}

	// Record component metadata is immutable at runtime; resolve names, types,
	// and the canonical constructor once per record class. See the matching
	// ClassValue note in SurrealFieldNames for the failure semantics.
	private static final ClassValue<RecordMeta> RECORD_META = new ClassValue<RecordMeta>() {
		@Override
		protected RecordMeta computeValue(final Class<?> clazz) {
			try {
				final java.lang.Object[] componentsArray = (java.lang.Object[]) GET_RECORD_COMPONENTS.invoke(clazz);
				final int count = componentsArray.length;
				final String[] names = new String[count];
				final Class<?>[] types = new Class<?>[count];
				final Type[] genericTypes = new Type[count];
				for (int i = 0; i < count; i++) {
					final java.lang.Object rc = componentsArray[i];
					final String componentName = (String) RC_GET_NAME.invoke(rc);
					names[i] = recordComponentSurrealName(clazz, componentName);
					types[i] = (Class<?>) RC_GET_TYPE.invoke(rc);
					genericTypes[i] = (Type) RC_GET_GENERIC_TYPE.invoke(rc);
				}
				ensureUniqueRecordComponentNames(clazz, names);
				final Constructor<?> constructor = clazz.getDeclaredConstructor(types);
				constructor.setAccessible(true);
				return new RecordMeta(names, types, genericTypes, constructor);
			} catch (ReflectiveOperationException e) {
				throw new SurrealException("Failed to read record metadata for " + clazz.getName(), e);
			}
		}
	};

	private static final class RecordMeta {
		final String[] names;
		final Class<?>[] types;
		final Type[] genericTypes;
		final Constructor<?> constructor;

		RecordMeta(String[] names, Class<?>[] types, Type[] genericTypes, Constructor<?> constructor) {
			this.names = names;
			this.types = types;
			this.genericTypes = genericTypes;
			this.constructor = constructor;
		}
	}

	private static <T> T convertRecord(final Class<T> clazz, final Object source) throws ReflectiveOperationException {
		if (GET_RECORD_COMPONENTS == null) {
			// Should be unreachable: isRecord() returned true, so the JVM exposes
			// RecordComponent.
			throw new SurrealException("Record reflection APIs unavailable for " + clazz.getName());
		}
		final RecordMeta meta = RECORD_META.get(clazz);
		final int count = meta.names.length;

		// Build a lookup of incoming entries keyed by name.
		final Map<String, Value> entries = new HashMap<>();
		final java.lang.Object[] args = new java.lang.Object[count];
		try {
			try (final EntryIterator iterator = entries(source)) {
				while (iterator.hasNext()) {
					try (final Entry entry = iterator.next()) {
						final Value previous = entries.put(entry.getKey(), entry.getValue());
						if (previous != null) {
							previous.close();
						}
					}
				}
			}

			for (int i = 0; i < count; i++) {
				final Value value = entries.get(meta.names[i]);
				final Class<?> type = meta.types[i];
				if (value == null) {
					args[i] = defaultForRecordComponent(type);
					continue;
				}
				final java.lang.Object converted = convertValueToType(value, type, meta.genericTypes[i]);
				if (converted == null) {
					args[i] = defaultForRecordComponent(type);
				} else {
					args[i] = converted;
				}
			}

			@SuppressWarnings("unchecked")
			final T instance;
			try {
				instance = (T) meta.constructor.newInstance(args);
			} catch (IllegalArgumentException e) {
				throw new SurrealException(
						"Cannot build the record " + clazz.getName() + ": " + describeMismatch(meta, args), e);
			}
			return instance;
		} finally {
			// Close every entry value, except one passed as-is to a Value component.
			for (final Value value : entries.values()) {
				if (!containsSame(args, value)) {
					value.close();
				}
			}
		}
	}

	// Names the first record component that received a value of the wrong type.
	private static String describeMismatch(final RecordMeta meta, final java.lang.Object[] args) {
		for (int i = 0; i < args.length; i++) {
			final Class<?> expected = MethodType.methodType(meta.types[i]).wrap().returnType();
			if (args[i] != null && !expected.isInstance(args[i])) {
				return "the component '" + meta.names[i] + "' of type " + meta.genericTypes[i].getTypeName()
						+ " cannot take a " + args[i].getClass().getName();
			}
		}
		return "a component value does not match its declared type";
	}

	private static boolean containsSame(final java.lang.Object[] array, final java.lang.Object element) {
		for (final java.lang.Object e : array) {
			if (e == element) {
				return true;
			}
		}
		return false;
	}

	private static String recordComponentSurrealName(final Class<?> clazz, final String componentName)
			throws NoSuchFieldException {
		return SurrealFieldNames.nameFor(clazz.getDeclaredField(componentName));
	}

	private static void ensureUniqueRecordComponentNames(final Class<?> clazz, final String[] names) {
		final Map<String, Boolean> seen = new HashMap<>();
		for (final String name : names) {
			if (seen.put(name, Boolean.TRUE) != null) {
				throw new SurrealException(
						"Duplicate SurrealDB field name '" + name + "' on record " + clazz.getName());
			}
		}
	}

	private static java.lang.Object defaultForRecordComponent(final Class<?> type) {
		if (Optional.class.equals(type)) {
			return Optional.empty();
		}
		if (type.isPrimitive()) {
			if (type == Boolean.TYPE)
				return Boolean.FALSE;
			if (type == Byte.TYPE)
				return (byte) 0;
			if (type == Short.TYPE)
				return (short) 0;
			if (type == Integer.TYPE)
				return 0;
			if (type == Long.TYPE)
				return 0L;
			if (type == Float.TYPE)
				return 0f;
			if (type == Double.TYPE)
				return 0d;
			if (type == Character.TYPE)
				return (char) 0;
		}
		return null;
	}

	private static <T> void initOptionalFields(Class<?> clazz, T target) throws IllegalAccessException {
		Class<?> c = clazz;
		while (c != null && c != java.lang.Object.class) {
			for (final Field field : c.getDeclaredFields()) {
				int mods = field.getModifiers();
				if (Modifier.isStatic(mods) || Modifier.isTransient(mods)) {
					continue;
				}
				if (Optional.class.equals(field.getType())) {
					field.setAccessible(true);
					if (field.get(target) == null) {
						field.set(target, Optional.empty());
					}
				}
			}
			c = c.getSuperclass();
		}
	}

	final T convert(final Value value) {
		try {
			if (value.isNone() || value.isNull())
				return null;

			if (!value.isObject())
				throw new SurrealException("Unexpected value: " + value);

			return convertObject(clazz, value);
		} catch (ReflectiveOperationException e) {
			throw new SurrealException("Failed to create instance of " + clazz.getName(), e);
		}
	}
}
