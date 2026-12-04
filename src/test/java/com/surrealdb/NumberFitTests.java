package com.surrealdb;

import java.math.BigDecimal;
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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

	private static BigDecimal wide(final int scale) {
		return new BigDecimal(BigInteger.ONE, scale);
	}

	private static void assertReadsBack(final Value v, final BigDecimal expected, final String label) {
		final DecimalHolder holder = v.get(DecimalHolder.class);
		assertEquals(0, expected.compareTo(holder.value), label);
	}

	@Test
	void unicodeDigitsAreCountedLikeAsciiOnes() {
		try (final Surreal surreal = connect()) {
			// BigDecimal reads Arabic-Indic digits, so a long run of them is refused as
			// fast as ASCII ones, and a short run still parses
			final Value many = textValue(surreal, "value", '٣', 294_900);
			assertTimeoutPreemptively(Duration.ofMillis(250), () -> {
				assertThrows(SurrealException.class, () -> many.get(DecimalHolder.class));
			});
			assertEquals(0,
					new BigDecimal(333).compareTo(textValue(surreal, "value", '٣', 3).get(DecimalHolder.class).value));
		}
	}

	@Test
	void byteArrayElementsAreBoundedBeforeAnyExpansion() {
		try (final Surreal surreal = connect()) {
			final char[] zeros = new char[100_000];
			java.util.Arrays.fill(zeros, '0');
			final String[] bad = {"[<bigdecimal> '1e147000']", "[<bigdecimal> '1e-147000']",
					"[<bigdecimal> '1." + new String(zeros) + "']", "[<bigdecimal> '-1e147000']"};
			for (final String element : bad) {
				final Value v = eval(surreal, "{ data: " + element + " }");
				assertTimeoutPreemptively(Duration.ofMillis(250), () -> {
					assertThrows(SurrealException.class, () -> v.get(ByteData.class));
				});
			}
			assertArrayEquals(new byte[]{5, -1, 0},
					eval(surreal, "{ data: [<bigdecimal> '5.0', <bigdecimal> '2.55e2', <bigdecimal> '0.000'] }")
							.get(ByteData.class).data);
		}
	}

	@Test
	void aWideBigDecimalReadsBackFromItsPositionalText() {
		try (final Surreal surreal = connect()) {
			// The embedded engine prints a bigdecimal positionally, so a scale of 150001
			// or 294910 is a string of about that many characters
			for (final int scale : new int[]{150_001, 294_910}) {
				final BigDecimal d = wide(scale);
				final Value v = surreal.query("RETURN { value: <string> $v }",
						Collections.singletonMap("v", ValueMut.createBigDecimalKind(d))).take(0);
				assertReadsBack(v, d, "scale " + scale);
			}
			// Zeros after the point are not significant digits, however many there are
			final char[] zeros = new char[147_455];
			java.util.Arrays.fill(zeros, '0');
			final char[] nines = new char[147_455];
			java.util.Arrays.fill(nines, '9');
			final String zerosThenDigits = "0." + new String(zeros) + new String(nines);
			final Value both = surreal.query("RETURN { value: $v }",
					Collections.singletonMap("v", ValueMut.createString(zerosThenDigits))).take(0);
			assertEquals(147_455, both.get(DecimalHolder.class).value.precision());
			// Past the longest positional text of an accepted value is refused fast
			final Value tooLong = textValue(surreal, "value", '0', 300_000);
			failsFast(SurrealException.class, () -> tooLong.get(DecimalHolder.class));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void aWideBigDecimalRoundTripsRemote(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "bigdecimal needs server 4.0+");
			for (final int scale : new int[]{150_001, 294_910}) {
				final BigDecimal d = wide(scale);
				// As sent (the server hands back its positional text) and cast back
				final Value sent = surreal
						.query("RETURN { value: $v }", Collections.singletonMap("v", ValueMut.createBigDecimalKind(d)))
						.take(0);
				assertReadsBack(sent, d, "sent, scale " + scale);
				final Value cast = surreal.query("RETURN { value: <bigdecimal> $v }",
						Collections.singletonMap("v", ValueMut.createBigDecimalKind(d))).take(0);
				assertReadsBack(cast, d, "cast, scale " + scale);
			}
		}
	}

	@Test
	void aDoubleBeyondTheFloatRangeThrows() {
		try (final Surreal surreal = connect()) {
			// The first double that rounds to an infinity as a float is halfway between the
			// largest float and the next power of two
			final double firstInfinite = (double) Float.MAX_VALUE + Math.ulp(Float.MAX_VALUE) / 2;
			assertTrue(Float.isInfinite((float) firstInfinite));
			assertTrue(!Float.isInfinite((float) Math.nextDown(firstInfinite)));
			final double[] over = {3.5e38, -3.5e38, 1e300, -1e300, Double.MAX_VALUE, firstInfinite, -firstInfinite};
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
			// 3.4028235e38 is Float.toString(Float.MAX_VALUE), and the doubles up to the
			// rounding threshold still read as the largest float, as in 2.x
			for (final double d : new double[]{3.4028235e38, Math.nextDown(firstInfinite)}) {
				final Map<String, ValueMut> one = Collections.singletonMap("v", ValueMut.createDouble(d));
				assertEquals(Float.MAX_VALUE, surreal.query("RETURN { floatPrimitive: $v }", one).take(0)
						.get(SizedNumbers.class).floatPrimitive);
			}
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
			// A whole number of any kind is a byte, as in 2.x
			assertArrayEquals(new byte[]{1, 2, -1, -128, 0},
					eval(surreal, "{ data: [1.0, 2dec, 255.0, -128.0f, 0.0] }").get(ByteData.class).data);
			for (final String bad : new String[]{"[300]", "[256]", "[-129]", "[1, 2, 1000000]", "[1.5]", "[300.0]",
					"[-129dec]", "[2.5dec]", "[1e30]", "[<float> 'NaN']", "[<float> 'inf']",
					"[18446744073709551615u64]"}) {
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
