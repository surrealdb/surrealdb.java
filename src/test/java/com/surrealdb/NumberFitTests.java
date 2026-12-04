package com.surrealdb;

import java.math.BigInteger;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.surrealdb.SizedNumberTests.failsFast;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.surrealdb.pojos.ByteData;
import com.surrealdb.pojos.DecimalHolder;
import com.surrealdb.pojos.SizedNumbers;

/**
 * Values that do not fit the Java field they are read into throw instead of
 * wrapping, and huge numbers are refused before they are expanded.
 */
public class NumberFitTests {

	private static final BigInteger U64_MAX = new BigInteger("18446744073709551615");

	private static Surreal connect() {
		final Surreal surreal = new Surreal();
		surreal.connect("memory").useNs("test_ns").useDb("test_db");
		return surreal;
	}

	private static Value eval(final Surreal surreal, final String expression) {
		return surreal.query("RETURN " + expression).take(0);
	}

	@Test
	void valuesThatDoNotFitAJavaFieldThrow() {
		try (final Surreal surreal = connect()) {
			final String[][] over = {{"bytePrimitive: 200u8", "200", "byte", "short"},
					{"bytePrimitive: 300", "300", "byte", "short"}, {"bytePrimitive: -129", "-129", "byte", "short"},
					{"byteObject: 128", "128", "java.lang.Byte", "short"},
					{"shortPrimitive: 65535u16", "65535", "short", "int"},
					{"shortObject: -32769", "-32769", "java.lang.Short", "int"},
					{"shortPrimitive: 32768", "32768", "short", "int"},
					{"intPrimitive: 4294967295u32", "4294967295", "int", "long"},
					{"intObject: 2147483648", "2147483648", "java.lang.Integer", "long"},
					{"intPrimitive: -2147483649", "-2147483649", "int", "long"},
					{"bytePrimitive: 70000", "70000", "byte", "int"}};
			for (final String[] c : over) {
				final Value v = eval(surreal, "{ " + c[0] + " }");
				final SurrealException e = assertThrows(SurrealException.class, () -> v.get(SizedNumbers.class), c[0]);
				assertTrue(
						e.getMessage().contains(c[1]) && e.getMessage().contains(c[2]) && e.getMessage().contains(c[3]),
						e.getMessage());
			}
			// Values that fit are read as before, whatever the source kind
			final SizedNumbers n = eval(surreal,
					"{ bytePrimitive: -128i8, byteObject: 127u8, shortPrimitive: -32768i16,"
							+ " shortObject: 255u8, intPrimitive: 65535u16, intObject: -2147483648i32,"
							+ " longPrimitive: 4294967295u32, longObject: 9223372036854775807u64 }")
					.get(SizedNumbers.class);
			assertEquals((byte) -128, n.bytePrimitive);
			assertEquals(Byte.valueOf((byte) 127), n.byteObject);
			assertEquals((short) -32768, n.shortPrimitive);
			assertEquals(Short.valueOf((short) 255), n.shortObject);
			assertEquals(65535, n.intPrimitive);
			assertEquals(Integer.valueOf(Integer.MIN_VALUE), n.intObject);
			assertEquals(4294967295L, n.longPrimitive);
			assertEquals(Long.valueOf(Long.MAX_VALUE), n.longObject);
			// An unsigned value fits the next wider signed type, and u64 a long or a
			// BigInteger
			assertEquals(200, eval(surreal, "{ intPrimitive: 200u8 }").get(SizedNumbers.class).intPrimitive);
			assertEquals((short) 200,
					eval(surreal, "{ shortPrimitive: 200u8 }").get(SizedNumbers.class).shortPrimitive);
			assertEquals(U64_MAX,
					eval(surreal, "{ bigInteger: 18446744073709551615u64 }").get(SizedNumbers.class).bigInteger);
		}
	}

	@Test
	void hugeNumbersAreRefusedBeforeTheyAreExpanded() {
		try (final Surreal surreal = connect()) {
			for (final String huge : new String[]{"1E+100000000", "-1E+100000000", "1E-100000000", "1E+147456"}) {
				final Value big = eval(surreal, "{ bigInteger: '" + huge + "' }");
				failsFast(SurrealException.class, () -> big.get(SizedNumbers.class));
				final Value dec = eval(surreal, "{ value: '" + huge + "' }");
				failsFast(SurrealException.class, () -> dec.get(DecimalHolder.class));
			}
			// A string of a million 7s is refused before it is parsed
			final char[] sevens = new char[1_000_000];
			java.util.Arrays.fill(sevens, '7');
			final Value longText = surreal.query("RETURN { value: $v }",
					Collections.singletonMap("v", ValueMut.createString(new String(sevens)))).take(0);
			failsFast(SurrealException.class, () -> longText.get(DecimalHolder.class));
			// Within the limits, a large exponent is expanded for a BigInteger (it is
			// 10^147454)
			final SizedNumbers ok = eval(surreal, "{ bigInteger: '1E+147454' }").get(SizedNumbers.class);
			assertEquals(BigInteger.TEN.pow(147_454), ok.bigInteger);
		}
	}

	private static Value textValue(final Surreal surreal, final String field, final char digit, final int count) {
		final char[] digits = new char[count];
		java.util.Arrays.fill(digits, digit);
		return surreal.query("RETURN { " + field + ": $v }",
				Collections.singletonMap("v", ValueMut.createString(new String(digits)))).take(0);
	}

	@Test
	void longDigitStringsAreRefusedBeforeTheyAreParsed() {
		try (final Surreal surreal = connect()) {
			// 442,000 digits used to take seconds to parse before being refused
			final Value asDecimal = textValue(surreal, "value", '7', 442_000);
			final Value asBigInteger = textValue(surreal, "bigInteger", '7', 442_000);
			for (final Executable read : new Executable[]{() -> asDecimal.get(DecimalHolder.class),
					() -> asBigInteger.get(SizedNumbers.class)}) {
				assertTimeoutPreemptively(Duration.ofMillis(250), () -> {
					assertThrows(SurrealException.class, read);
				});
			}
			// One digit more than the engine accepts is refused as well...
			final Value tooMany = textValue(surreal, "value", '7', 147_456);
			final SurrealException e = assertThrows(SurrealException.class, () -> tooMany.get(DecimalHolder.class));
			assertTrue(e.getMessage().contains("147455"), e.getMessage());
			// ...while the longest accepted string still parses
			final DecimalHolder ok = textValue(surreal, "value", '9', 147_455).get(DecimalHolder.class);
			assertEquals(147_455, ok.value.precision());
			final SizedNumbers okInteger = textValue(surreal, "bigInteger", '9', 147_455).get(SizedNumbers.class);
			assertEquals(147_455, okInteger.bigInteger.toString().length());
		}
	}

	@Test
	void aDoubleBeyondTheFloatRangeThrows() {
		try (final Surreal surreal = connect()) {
			final double[] over = {3.5e38, -3.5e38, 1e300, -1e300, Double.MAX_VALUE,
					Math.nextUp((double) Float.MAX_VALUE)};
			for (final double d : over) {
				final Value v = surreal.query("RETURN { floatPrimitive: $v, floatObject: $v }",
						Collections.singletonMap("v", ValueMut.createDouble(d))).take(0);
				final SurrealException e = assertThrows(SurrealException.class, () -> v.get(SizedNumbers.class),
						Double.toString(d));
				assertTrue(e.getMessage().toLowerCase().contains("float"), e.getMessage());
			}
			// The largest float, the infinities and NaN pass through, and a double field
			// takes everything
			final Map<String, ValueMut> vars = new HashMap<>();
			vars.put("v", ValueMut.createDouble(Float.MAX_VALUE));
			vars.put("w", ValueMut.createDouble(1e300));
			final SizedNumbers max = surreal
					.query("RETURN { floatPrimitive: $v, floatObject: $v, doublePrimitive: $w }", vars).take(0)
					.get(SizedNumbers.class);
			assertEquals(Float.MAX_VALUE, max.floatPrimitive);
			assertEquals(1e300, max.doublePrimitive);
			final SizedNumbers inf = eval(surreal, "{ floatPrimitive: <float> 'inf', floatObject: <float> '-inf' }")
					.get(SizedNumbers.class);
			assertEquals(Float.POSITIVE_INFINITY, inf.floatPrimitive);
			assertEquals(Float.NEGATIVE_INFINITY, inf.floatObject);
			assertTrue(Float
					.isNaN(eval(surreal, "{ floatPrimitive: <float> 'NaN' }").get(SizedNumbers.class).floatPrimitive));
			// Integers cannot overflow a float: even u64::MAX is far below its range
			assertEquals(1.8446744e19f, eval(surreal, "{ floatPrimitive: 18446744073709551615u64 }")
					.get(SizedNumbers.class).floatPrimitive);
		}
	}

	@Test
	void byteArrayElementsAreReadAsUnsignedOrSignedBytes() {
		try (final Surreal surreal = connect()) {
			// The write side stores each byte as 0..255, so that range is read back
			assertArrayEquals(new byte[]{0, 1, 127, -128, -56, -1},
					eval(surreal, "{ data: [0, 1, 127, 128, 200, 255] }").get(ByteData.class).data);
			assertArrayEquals(new byte[]{-128, -1, 5},
					eval(surreal, "{ data: [-128, -1, 5] }").get(ByteData.class).data);
			for (final String bad : new String[]{"[300]", "[256]", "[-129]", "[1, 2, 1000000]", "[1.5]"}) {
				final Value v = eval(surreal, "{ data: " + bad + " }");
				assertThrows(SurrealException.class, () -> v.get(ByteData.class), bad);
			}
			// A byte[] round trips through the write side
			final ByteData in = new ByteData();
			in.data = new byte[]{-128, -1, 0, 1, 127};
			assertEquals(in, surreal.create(ByteData.class, new RecordId("byte_data_fit", 1L), in));
		}
	}
}
