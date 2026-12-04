package com.surrealdb;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.time.Duration;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.surrealdb.pojos.DecimalHolder;
import com.surrealdb.pojos.SizedNumbers;

/**
 * Sized number kinds (SurrealDB 4.0): i8, u8, i16, u16, i32, u32, u64, f16 and
 * f32, next to the historical int, float and decimal.
 */
public class SizedNumberTests {

	private static final BigInteger U64_MAX = new BigInteger("18446744073709551615");

	/** Runs {@code body} and expects it to throw {@code type} within a second. */
	static <T extends Throwable> T failsFast(final Class<T> type, final Executable body) {
		final java.util.concurrent.atomic.AtomicReference<T> thrown = new java.util.concurrent.atomic.AtomicReference<>();
		assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
			thrown.set(assertThrows(type, body));
		});
		return thrown.get();
	}

	private static Surreal connect() {
		final Surreal surreal = new Surreal();
		surreal.connect("memory").useNs("test_ns").useDb("test_db");
		return surreal;
	}

	private static Value eval(final Surreal surreal, final String expression) {
		return surreal.query("RETURN " + expression).take(0);
	}

	private static String typeOf(final Surreal surreal, final ValueMut value) {
		return surreal.query("RETURN type::of($v)", Collections.singletonMap("v", value)).take(0).getString();
	}

	// ------------------------------------------------------------------
	// Read side
	// ------------------------------------------------------------------

	@Test
	void readIntegerKinds() {
		try (final Surreal surreal = connect()) {
			final java.lang.Object[][] cases = {{"-128i8", NumberType.I8, -128L}, {"255u8", NumberType.U8, 255L},
					{"-32768i16", NumberType.I16, -32768L}, {"65535u16", NumberType.U16, 65535L},
					{"-2147483648i32", NumberType.I32, -2147483648L}, {"4294967295u32", NumberType.U32, 4294967295L},
					{"-9223372036854775808i64", NumberType.INT, Long.MIN_VALUE},
					{"9223372036854775807u64", NumberType.U64, Long.MAX_VALUE}};
			for (final java.lang.Object[] c : cases) {
				final Value v = eval(surreal, (String) c[0]);
				final String label = (String) c[0];
				assertTrue(v.isNumber(), label);
				assertEquals(c[1], v.getNumberType(), label);
				assertTrue(v.isLong(), label);
				assertFalse(v.isBigInteger(), label);
				assertFalse(v.isDouble(), label);
				assertFalse(v.isBigDecimal(), label);
				assertEquals(((Long) c[2]).longValue(), v.getLong(), label);
				assertEquals(BigInteger.valueOf((Long) c[2]), v.getBigInteger(), label);
				assertEquals(((NumberType) c[1]).getSurrealName(), eval(surreal, "type::of(" + c[0] + ")").getString());
			}
		}
	}

	@Test
	void readFloatKinds() {
		try (final Surreal surreal = connect()) {
			final java.lang.Object[][] cases = {{"1.5f16", NumberType.F16, 1.5d}, {"-0.25f32", NumberType.F32, -0.25d},
					{"1.5f64", NumberType.FLOAT, 1.5d}, {"1.5f", NumberType.FLOAT, 1.5d},
					// 65504 is the largest finite f16
					{"65504f16", NumberType.F16, 65504d},};
			for (final java.lang.Object[] c : cases) {
				final Value v = eval(surreal, (String) c[0]);
				final String label = (String) c[0];
				assertTrue(v.isNumber(), label);
				assertEquals(c[1], v.getNumberType(), label);
				assertTrue(v.isDouble(), label);
				assertFalse(v.isLong(), label);
				assertFalse(v.isBigInteger(), label);
				assertEquals((Double) c[2], v.getDouble(), 0d, label);
				assertTrue(v.getNumberType().isFloatingPoint(), label);
			}
		}
	}

	@Test
	void readBigDecimal() {
		try (final Surreal surreal = connect()) {
			final String text = "123456789012345678901234567890123456789.5";
			final Value v = eval(surreal, "<bigdecimal> \"" + text + "\"");
			assertTrue(v.isNumber());
			assertEquals(NumberType.BIGDECIMAL, v.getNumberType());
			assertTrue(v.isBigDecimal());
			assertFalse(v.isLong());
			assertFalse(v.isDouble());
			assertFalse(v.getNumberType().isInteger());
			assertEquals(new java.math.BigDecimal(text), v.getBigDecimal());
		}
	}

	@Test
	void bigDecimalFieldsAcceptAnyNumericKind() {
		try (final Surreal surreal = connect()) {
			assertEquals(new BigDecimal("200"), decimalField(surreal, "200u8"));
			assertEquals(new BigDecimal("-5"), decimalField(surreal, "-5i8"));
			assertEquals(new BigDecimal(U64_MAX), decimalField(surreal, "18446744073709551615u64"));
			assertEquals(BigDecimal.valueOf(1.5d), decimalField(surreal, "1.5f32"));
			assertEquals(BigDecimal.valueOf(2.5d), decimalField(surreal, "2.5f64"));
			assertEquals(new BigDecimal("1.25"), decimalField(surreal, "<decimal> 1.25"));
			assertEquals(new BigDecimal("123456789012345678901234567890123456789.5"),
					decimalField(surreal, "<bigdecimal> \"123456789012345678901234567890123456789.5\""));
			for (final double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
				final Value v = surreal
						.query("RETURN { value: $v }", Collections.singletonMap("v", ValueMut.createDouble(bad)))
						.take(0);
				assertThrows(SurrealException.class, () -> v.get(DecimalHolder.class), String.valueOf(bad));
			}
		}
	}

	private static BigDecimal decimalField(final Surreal surreal, final String literal) {
		return eval(surreal, "{ value: " + literal + " }").get(DecimalHolder.class).value;
	}

	private static final String[] BIG_DECIMALS = {"123456789012345678901234567890123456789.5",
			"-123456789012345678901234567890123456789.5", "0.12345678901234567890123456789012",
			"1.00000000000000000000000000000000000001"};

	@Test
	void bigDecimalIsWrittenAsDecimalLikeDriver22() {
		try (final Surreal surreal = connect()) {
			// 1/3 at 34 digits is rounded to the 28 of a decimal, and a TYPE decimal field
			// takes it
			final BigDecimal third = BigDecimal.ONE.divide(new BigDecimal(3), MathContext.DECIMAL128);
			assertEquals(34, third.precision());
			final Value v = surreal
					.query("RETURN [type::of($v), $v]", Collections.singletonMap("v", ValueMut.createBigDecimal(third)))
					.take(0);
			assertEquals("decimal", v.getArray().get(0).getString());
			assertEquals(new BigDecimal("0.3333333333333333333333333333"), v.getArray().get(1).getBigDecimal());
			surreal.query("DEFINE TABLE decimal_typed SCHEMAFULL; DEFINE FIELD value ON decimal_typed TYPE decimal;");
			final Value created = surreal.query("CREATE decimal_typed:1 SET value = $v RETURN VALUE value",
					Collections.singletonMap("v", ValueMut.createBigDecimal(third))).take(0);
			assertEquals(new BigDecimal("0.3333333333333333333333333333"), created.getArray().get(0).getBigDecimal());
			// The edges of a decimal, and exponent forms that BigDecimal.toString() prints
			final String[][] fits = {{"79228162514264337593543950335", "79228162514264337593543950335"},
					{"-79228162514264337593543950335", "-79228162514264337593543950335"},
					{"0.1234567890123456789012345678", "0.1234567890123456789012345678"}, {"1E+3", "1000"},
					{"1E-7", "0.0000001"}, {"1.5E+20", "150000000000000000000"}, {"0E+500", "0"}, {"1E-40", "0"},
					{"1E-1000000000", "0"}};
			for (final String[] c : fits) {
				final Value d = surreal.query("RETURN [type::of($v), $v]",
						Collections.singletonMap("v", ValueMut.createBigDecimal(new BigDecimal(c[0])))).take(0);
				assertEquals("decimal", d.getArray().get(0).getString(), c[0]);
				assertEquals(0, new BigDecimal(c[1]).compareTo(d.getArray().get(1).getBigDecimal()), c[0]);
			}
		}
	}

	@Test
	void bigDecimalThatDoesNotFitADecimalThrowsAClearError() {
		final BigInteger twoPow100 = BigInteger.ONE.shiftLeft(100);
		final BigDecimal[] over = {new BigDecimal(twoPow100), new BigDecimal(twoPow100.negate()),
				new BigDecimal("79228162514264337593543950336"), new BigDecimal("1E+40"),
				new BigDecimal("1E+100000000"), new BigDecimal("-1E+100000000")};
		for (final BigDecimal d : over) {
			final SurrealException e = failsFast(SurrealException.class, () -> ValueMut.createBigDecimal(d));
			assertTrue(e.getMessage().contains("createBigDecimalKind"), e.getMessage());
			assertTrue(e.getMessage().length() < 400, e.getMessage());
		}
		// A BigInteger beyond 96 bits goes through the same path
		assertThrows(SurrealException.class, () -> ValueBoxing.boxBigInteger(twoPow100));
		assertThrows(SurrealException.class, () -> ValueBoxing.boxBigInteger(BigInteger.ONE.shiftLeft(10_000_000)));
		try (final Surreal surreal = connect()) {
			assertThrows(SurrealException.class,
					() -> surreal.query("RETURN $v", Collections.singletonMap("v", twoPow100)));
			assertThrows(SurrealException.class,
					() -> surreal.query("RETURN $v", Collections.singletonMap("v", new BigDecimal("1E+100000000"))));
		}
	}

	@Test
	void bigDecimalKindKeepsTheExactValue() {
		try (final Surreal surreal = connect()) {
			bigDecimalKindIsExact(surreal, false);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void bigDecimalKindIsSentAsAStringRemote(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "bigdecimal needs server 4.0+");
			bigDecimalKindIsExact(surreal, true);
		}
	}

	private static void bigDecimalKindIsExact(final Surreal surreal, final boolean remote) {
		final BigInteger twoPow100 = BigInteger.ONE.shiftLeft(100);
		final BigDecimal[] cases = {new BigDecimal(twoPow100), new BigDecimal(twoPow100.negate()),
				new BigDecimal(BIG_DECIMALS[0]), new BigDecimal(BIG_DECIMALS[1]), new BigDecimal(BIG_DECIMALS[2]),
				new BigDecimal(BIG_DECIMALS[3]), BigDecimal.ONE.divide(new BigDecimal(3), MathContext.DECIMAL128),
				new BigDecimal("79228162514264337593543950336"), new BigDecimal("1E+40"), new BigDecimal("1E-40"),
				new BigDecimal("1.5000000000000000000000000000000"), new BigDecimal("12345E+100000"),
				new BigDecimal("1E-100000")};
		for (final BigDecimal in : cases) {
			final String label = in.toString().length() > 60 ? in.toString().substring(0, 60) : in.toString();
			final Value v = surreal.query("RETURN [type::of($v), $v]",
					Collections.singletonMap("v", ValueMut.createBigDecimalKind(in))).take(0);
			if (remote) {
				// The SDK sends the value as a decimal when it fits one and as a string
				// otherwise: the digits are exact, the kind is lost, and a cast in the query
				// restores it.
				assertEquals(fitsDecimal(in) ? "decimal" : "string", v.getArray().get(0).getString(), label);
				final Value cast = surreal.query("RETURN [type::of(<bigdecimal> $v), <bigdecimal> $v]",
						Collections.singletonMap("v", ValueMut.createBigDecimalKind(in))).take(0);
				assertEquals("bigdecimal", cast.getArray().get(0).getString(), label);
				assertEquals(0, in.compareTo(cast.getArray().get(1).getBigDecimal()), label);
			} else {
				assertEquals("bigdecimal", v.getArray().get(0).getString(), label);
				assertEquals(0, in.compareTo(v.getArray().get(1).getBigDecimal()), label);
			}
		}
	}

	private static boolean fitsDecimal(final BigDecimal d) {
		BigDecimal n = d.stripTrailingZeros();
		if (n.scale() < 0) {
			n = n.setScale(0);
		}
		return n.scale() <= 28 && n.unscaledValue().abs().bitLength() <= 96;
	}

	@Test
	void bigDecimalKindRefusesValuesBeyondTheEngineLimitsFast() {
		final BigDecimal[] over = {new BigDecimal("1E+100000000"), new BigDecimal("-1E+100000000"),
				new BigDecimal("1E-100000000"), new BigDecimal("1E+147456"), new BigDecimal("1E-294911"),
				new BigDecimal(BigInteger.TEN.pow(147_455)), new BigDecimal(BigInteger.ONE, 294_911),
				new BigDecimal(BigInteger.ZERO, 294_911)};
		for (final BigDecimal d : over) {
			failsFast(IllegalArgumentException.class, () -> ValueMut.createBigDecimalKind(d));
		}
		// At the limits, in a scientific spelling the engine reads and in one it does
		// not (1E-294910 is read as 0.000...1)
		try (final Surreal surreal = connect()) {
			final BigDecimal[] atLimit = {new BigDecimal("1E+147454"), new BigDecimal("1E-147455"),
					new BigDecimal("1E-147456"), new BigDecimal("1E-294910"), new BigDecimal("-1E-294910"),
					new BigDecimal(BigInteger.TEN.pow(147_454)), new BigDecimal("0E+100000000"),
					new BigDecimal("0E-294910")};
			for (final BigDecimal d : atLimit) {
				final Value v = surreal.query("RETURN [type::of($v), $v]",
						Collections.singletonMap("v", ValueMut.createBigDecimalKind(d))).take(0);
				assertEquals("bigdecimal", v.getArray().get(0).getString(), d.toString().substring(0, 8));
				assertEquals(0, d.compareTo(v.getArray().get(1).getBigDecimal()));
			}
		}
	}

	// A value of the given digits (a 1 followed by zeros) and scale, or a zero of
	// that scale when there are no digits.
	private static BigDecimal bigDecimalOf(final int digits, final int scale) {
		return new BigDecimal(digits == 0 ? BigInteger.ZERO : BigInteger.TEN.pow(digits - 1), scale);
	}

	@Test
	void bigDecimalKindAcceptsExactlyWhatTheEngineAccepts() {
		final int max = 147_455;
		final int maxScale = 294_910;
		// Each pair is the number of digits and the scale, on both sides of every limit
		final int[][] cases = {{1, maxScale}, {1, maxScale + 1}, {1, -(max - 1)}, {1, -max}, {max, 0}, {max + 1, 0},
				{max, 16_383}, {max, maxScale}, {max, maxScale + 1}, {max - 10, -10}, {max - 10, -11}, {5, max + 1},
				{1, -5}, {0, maxScale}, {0, maxScale + 1}, {0, -300_000}, {1, 7}, {3, 40}};
		try (final Surreal surreal = connect()) {
			for (final int[] c : cases) {
				final BigDecimal d = bigDecimalOf(c[0], c[1]);
				final String label = c[0] + " digits, scale " + c[1];
				boolean javaAccepts = true;
				try {
					ValueMut.createBigDecimalKind(d);
				} catch (IllegalArgumentException e) {
					javaAccepts = false;
				}
				// The engine's own parser, given the positional digits
				boolean engineAccepts = true;
				try {
					surreal.query("RETURN <bigdecimal> $s",
							Collections.singletonMap("s", ValueMut.createString(d.toPlainString()))).take(0);
				} catch (SurrealException e) {
					engineAccepts = false;
				}
				assertEquals(engineAccepts, javaAccepts, label);
			}
		}
	}

	@Test
	void bigDecimalAndBigIntegerFieldsReadStrings() {
		try (final Surreal surreal = connect()) {
			assertEquals(new BigDecimal("123456789012345678901234567890123456789.5"),
					eval(surreal, "{ value: '123456789012345678901234567890123456789.5' }")
							.get(DecimalHolder.class).value);
			assertEquals(new BigDecimal("-1E+3"), eval(surreal, "{ value: '-1E+3' }").get(DecimalHolder.class).value);
			assertEquals(U64_MAX,
					eval(surreal, "{ bigInteger: '18446744073709551615' }").get(SizedNumbers.class).bigInteger);
			assertEquals(BigInteger.valueOf(5),
					eval(surreal, "{ bigInteger: '5.0' }").get(SizedNumbers.class).bigInteger);
			for (final String bad : new String[]{"'abc'", "''", "'1.5.2'", "'NaN'"}) {
				final Value v = eval(surreal, "{ value: " + bad + " }");
				assertThrows(SurrealException.class, () -> v.get(DecimalHolder.class), bad);
				final Value b = eval(surreal, "{ bigInteger: " + bad + " }");
				assertThrows(SurrealException.class, () -> b.get(SizedNumbers.class), bad);
			}
			final Value fraction = eval(surreal, "{ bigInteger: '1.5' }");
			assertThrows(SurrealException.class, () -> fraction.get(SizedNumbers.class));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void bigDecimalFieldRoundTripsRemote(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "bigdecimal needs server 4.0+");
			long id = 0;
			// A plain BigDecimal is a decimal, which comes back as it is
			for (final String text : new String[]{"79228162514264337593543950335", "-0.1234567890123456789012345678"}) {
				final DecimalHolder in = new DecimalHolder();
				in.value = new BigDecimal(text);
				id++;
				final DecimalHolder created = surreal.create(DecimalHolder.class, new RecordId("decimal_remote", id),
						in);
				assertEquals(in.value, created.value, text);
				final DecimalHolder selected = surreal.query("SELECT * FROM ONLY decimal_remote:" + id).take(0)
						.get(DecimalHolder.class);
				assertEquals(in.value, selected.value, text);
			}
			// A bigdecimal is sent as a string and the typed field reads that back
			for (final String text : BIG_DECIMALS) {
				id++;
				final java.util.Map<String, java.lang.Object> vars = new java.util.HashMap<>();
				vars.put("id", id);
				vars.put("v", ValueMut.createBigDecimalKind(new BigDecimal(text)));
				surreal.query("CREATE type::record('decimal_remote', $id) CONTENT { value: $v }", vars);
				final Value stored = surreal.query("RETURN type::of(decimal_remote:" + id + ".value)").take(0);
				assertEquals("string", stored.getString(), text);
				final DecimalHolder selected = surreal.query("SELECT * FROM ONLY decimal_remote:" + id).take(0)
						.get(DecimalHolder.class);
				assertEquals(new BigDecimal(text), selected.value, text);
			}
		}
	}

	@Test
	void arrayOfAcceptsASizedNumberLikeAListDoes() {
		try (final Surreal surreal = connect()) {
			final ValueMut u8 = ValueMut.createU8(200);
			final Array array = Array.of(u8, 1L);
			final Value kinds = surreal
					.query("RETURN [type::of($a[0]), type::of($a[1])]", Collections.singletonMap("a", array)).take(0);
			assertEquals("['u8', 'int']", kinds.toString());
			// The caller's value was copied, so it is still usable
			assertEquals("u8", typeOf(surreal, u8));
			final Value viaList = surreal
					.query("RETURN type::of($l[0])", Collections.singletonMap("l", java.util.Arrays.asList(u8)))
					.take(0);
			assertEquals("u8", viaList.getString());
			// A record id key holds plain values, so a ValueMut is refused with a clear
			// message
			final IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Id.from(u8, "x"));
			assertTrue(e.getMessage().contains("record id key"), e.getMessage());
			assertTrue(Id.from(5L, "x") != null);
		}
	}

	@Test
	void aSizedNumberIsRefusedAnywhereInARecordIdKey() {
		try (final Surreal surreal = connect()) {
			// Nesting does not get around the guard: not through an Array, nor deeper
			final java.util.List<java.lang.Object> sized = java.util.Arrays.asList(Array.of(ValueMut.createU8(1)),
					Array.of("a", Array.of(1L, ValueMut.createF32(1f))),
					Array.of(Array.of(Array.of(ValueMut.createU64(1)))), Array.of(ValueMut.createI16((short) 1)),
					Array.of(ValueMut.createBigDecimalKind(new java.math.BigDecimal("1.5"))));
			for (final java.lang.Object element : sized) {
				final IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Id.from(element));
				assertTrue(e.getMessage().contains("record id key"), e.getMessage());
				assertThrows(IllegalArgumentException.class, () -> Id.from("x", element));
				assertThrows(IllegalArgumentException.class, () -> Id.fromList(java.util.Arrays.asList(element)));
				assertThrows(IllegalArgumentException.class, () -> new RecordId("t", (Array) element));
			}
			// An object holding a sized number inside a key is refused as well
			final Value object = surreal.query("RETURN { a: { b: 1u8 } }").take(0);
			try (final com.surrealdb.Object o = object.getObject()) {
				assertThrows(IllegalArgumentException.class, () -> new RecordId("t", o));
				assertThrows(IllegalArgumentException.class, () -> Id.from(o));
			}
			// ... and so is a record id that holds one, inside an array or an id
			final Value nestedId = surreal.query("RETURN t:[1u8]").take(0);
			assertTrue(nestedId.isRecordId());
			{
				final RecordId inner = nestedId.getRecordId();
				final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
						() -> new RecordId("t", Array.of(inner)));
				assertTrue(e.getMessage().contains("u8"), e.getMessage());
				assertThrows(IllegalArgumentException.class, () -> Id.from(inner));
				assertThrows(IllegalArgumentException.class, () -> Id.from("x", Array.of(inner)));
				assertThrows(IllegalArgumentException.class, () -> Id.from(inner.getId()));
			}
			// The message names a bigdecimal accurately
			final IllegalArgumentException big = assertThrows(IllegalArgumentException.class,
					() -> Id.from(Array.of(ValueMut.createBigDecimalKind(new java.math.BigDecimal("1.5")))));
			assertTrue(big.getMessage().contains("bigdecimal"), big.getMessage());
			// A plain record id inside a key is fine
			{
				final RecordId plain = new RecordId("t", 1L);
				assertTrue(Id.from("x", plain) != null);
				assertTrue(new RecordId("t", Array.of(plain)) != null);
			}
			// A ValueMut at any depth of a Java value is still refused, and plain values
			// (every Java number is an i64 or f64) are accepted at any depth
			assertTrue(Id.from(Array.of(ValueMut.createString("x"))) != null);
			assertTrue(
					Id.from(Array.of(1, 2L, (short) 3, (byte) 4, 5.5, 6.5f, "x", Array.of(7, Array.of(8L)))) != null);
			assertTrue(new RecordId("sized_key", Array.of(1, Array.of(2L))) != null);
		}
	}

	@Test
	void historicalKindsAreUnchanged() {
		try (final Surreal surreal = connect()) {
			final Value i = eval(surreal, "5");
			assertEquals(NumberType.INT, i.getNumberType());
			assertTrue(i.isLong());
			assertFalse(i.isDouble());
			assertEquals(5L, i.getLong());

			final Value f = eval(surreal, "5.5f");
			assertEquals(NumberType.FLOAT, f.getNumberType());
			assertTrue(f.isDouble());
			assertFalse(f.isLong());
			assertEquals(5.5d, f.getDouble(), 0d);

			final Value d = eval(surreal, "5.5dec");
			assertEquals(NumberType.DECIMAL, d.getNumberType());
			assertTrue(d.isBigDecimal());
			assertFalse(d.isLong());
			assertFalse(d.isDouble());
			assertFalse(d.isBigInteger());
		}
	}

	@Test
	void numberTypeOnNonNumberThrows() {
		try (final Surreal surreal = connect()) {
			final Value s = eval(surreal, "'text'");
			assertFalse(s.isNumber());
			assertThrows(NullPointerException.class, s::getNumberType);
			assertThrows(NullPointerException.class, s::getBigInteger);
		}
	}

	@Test
	void u64AboveLongMaxIsNotALong() {
		try (final Surreal surreal = connect()) {
			// Long.MAX_VALUE + 1 and u64::MAX
			for (final String literal : new String[]{"9223372036854775808u64", "18446744073709551615u64"}) {
				final Value v = eval(surreal, literal);
				assertEquals(NumberType.U64, v.getNumberType(), literal);
				assertFalse(v.isLong(), literal);
				assertFalse(v.isDouble(), literal);
				assertTrue(v.isBigInteger(), literal);
				assertEquals(new BigInteger(literal.replace("u64", "")), v.getBigInteger(), literal);
				// Must fail loudly instead of wrapping into a negative long
				final SurrealException e = assertThrows(SurrealException.class, v::getLong, literal);
				assertTrue(e.getMessage().contains("getBigInteger"), e.getMessage());
			}
			assertEquals(U64_MAX, eval(surreal, "18446744073709551615u64").getBigInteger());
		}
	}

	@Test
	void sizedKindsKeepTheirWidthWhenStored() {
		try (final Surreal surreal = connect()) {
			final Response r = surreal.query("CREATE sized:1 SET a = 5i8, b = 200u8, c = 1.5f32, d = 2.5f16, e = 7u64;"
					+ "SELECT type::of(a) AS a, type::of(b) AS b, type::of(c) AS c, type::of(d) AS d, type::of(e) AS e FROM sized;"
					+ "SELECT * FROM sized;");
			final Object row = r.take(1).getArray().get(0).getObject();
			assertEquals("i8", row.get("a").getString());
			assertEquals("u8", row.get("b").getString());
			assertEquals("f32", row.get("c").getString());
			assertEquals("f16", row.get("d").getString());
			assertEquals("u64", row.get("e").getString());
			final Object stored = r.take(2).getArray().get(0).getObject();
			assertEquals(NumberType.I8, stored.get("a").getNumberType());
			assertEquals(NumberType.U8, stored.get("b").getNumberType());
			assertEquals(NumberType.F32, stored.get("c").getNumberType());
			assertEquals(NumberType.F16, stored.get("d").getNumberType());
			assertEquals(NumberType.U64, stored.get("e").getNumberType());
		}
	}

	@Test
	void typedFieldProducesSizedKind() {
		try (final Surreal surreal = connect()) {
			surreal.query("DEFINE TABLE typed SCHEMAFULL;" + "DEFINE FIELD small ON typed TYPE i8;"
					+ "DEFINE FIELD half ON typed TYPE f16;" + "DEFINE FIELD big ON typed TYPE u64;");
			final Response r = surreal.query("CREATE typed:1 SET small = 7, half = 0.5, big = 18446744073709551615u64;"
					+ "SELECT * FROM typed;");
			final Object stored = r.take(1).getArray().get(0).getObject();
			assertEquals(NumberType.I8, stored.get("small").getNumberType());
			assertEquals(7L, stored.get("small").getLong());
			assertEquals(NumberType.F16, stored.get("half").getNumberType());
			assertEquals(0.5d, stored.get("half").getDouble(), 0d);
			assertEquals(NumberType.U64, stored.get("big").getNumberType());
			assertEquals(U64_MAX, stored.get("big").getBigInteger());
		}
	}

	// ------------------------------------------------------------------
	// POJO conversion
	// ------------------------------------------------------------------

	@Test
	void pojoIsFilledFromSizedNumbers() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal,
					"{ bytePrimitive: -5i8, byteObject: 100u8, shortPrimitive: -300i16, shortObject: 30000u16,"
							+ " intPrimitive: -70000i32, intObject: 2000000000u32,"
							+ " longPrimitive: 9223372036854775807u64, longObject: 4294967295u32,"
							+ " floatPrimitive: 1.5f32, floatObject: 2.5f16,"
							+ " doublePrimitive: 0.25f32, doubleObject: 1.5f16,"
							+ " bigInteger: 18446744073709551615u64 }");
			final SizedNumbers n = v.get(SizedNumbers.class);
			assertEquals((byte) -5, n.bytePrimitive);
			assertEquals(Byte.valueOf((byte) 100), n.byteObject);
			assertEquals((short) -300, n.shortPrimitive);
			assertEquals(Short.valueOf((short) 30000), n.shortObject);
			assertEquals(-70000, n.intPrimitive);
			assertEquals(Integer.valueOf(2000000000), n.intObject);
			assertEquals(Long.MAX_VALUE, n.longPrimitive);
			assertEquals(Long.valueOf(4294967295L), n.longObject);
			assertEquals(1.5f, n.floatPrimitive, 0f);
			assertEquals(Float.valueOf(2.5f), n.floatObject);
			assertEquals(0.25d, n.doublePrimitive, 0d);
			assertEquals(Double.valueOf(1.5d), n.doubleObject);
			assertEquals(U64_MAX, n.bigInteger);
		}
	}

	@Test
	void pojoNumericFieldsAcceptAnyNumericKind() {
		try (final Surreal surreal = connect()) {
			// Integer kinds into float and double fields, float kinds into float and double
			final Value v = eval(surreal,
					"{ floatPrimitive: 7u8, floatObject: 9i16, doublePrimitive: 3i32, doubleObject: 4u32,"
							+ " longPrimitive: 12i8, intPrimitive: 13u16, shortPrimitive: 14u8, bytePrimitive: 15u8 }");
			final SizedNumbers n = v.get(SizedNumbers.class);
			assertEquals(7f, n.floatPrimitive, 0f);
			assertEquals(Float.valueOf(9f), n.floatObject);
			assertEquals(3d, n.doublePrimitive, 0d);
			assertEquals(Double.valueOf(4d), n.doubleObject);
			assertEquals(12L, n.longPrimitive);
			assertEquals(13, n.intPrimitive);
			assertEquals((short) 14, n.shortPrimitive);
			assertEquals((byte) 15, n.bytePrimitive);
		}
	}

	@Test
	void pojoLongFieldRejectsU64AboveLongMax() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "{ longPrimitive: 18446744073709551615u64 }");
			final SurrealException e = assertThrows(SurrealException.class, () -> v.get(SizedNumbers.class));
			assertTrue(e.getMessage().contains("18446744073709551615"), e.getMessage());
		}
	}

	@Test
	void pojoBigIntegerFieldReadsAnIntegralDecimal() {
		try (final Surreal surreal = connect()) {
			// A u64 above Long.MAX_VALUE is sent as a decimal over a remote connection.
			final SizedNumbers big = eval(surreal, "{ bigInteger: <decimal> \"18446744073709551615\" }")
					.get(SizedNumbers.class);
			assertEquals(U64_MAX, big.bigInteger);
			final SizedNumbers small = eval(surreal, "{ bigInteger: <decimal> 5 }").get(SizedNumbers.class);
			assertEquals(BigInteger.valueOf(5), small.bigInteger);
			final Value fractional = eval(surreal, "{ bigInteger: <decimal> 1.5 }");
			final SurrealException e = assertThrows(SurrealException.class, () -> fractional.get(SizedNumbers.class));
			assertTrue(e.getMessage().contains("1.5"), e.getMessage());
		}
	}

	@Test
	void pojoByteAndBigIntegerFieldsRoundTripEmbedded() {
		try (final Surreal surreal = connect()) {
			pojoByteAndBigIntegerRoundTrip(surreal);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void pojoByteAndBigIntegerFieldsRoundTripRemote(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "sized numbers need server 4.0+");
			pojoByteAndBigIntegerRoundTrip(surreal);
		}
	}

	private static void pojoByteAndBigIntegerRoundTrip(final Surreal surreal) {
		final java.lang.Object[][] cases = {{BigInteger.valueOf(42), "int"},
				{BigInteger.valueOf(Long.MAX_VALUE), "int"}, {BigInteger.valueOf(Long.MIN_VALUE), "int"},
				{U64_MAX, "decimal"}, {BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE), "decimal"}};
		long id = 0;
		for (final java.lang.Object[] c : cases) {
			final SizedNumbers in = new SizedNumbers();
			in.bytePrimitive = (byte) -5;
			in.byteObject = (byte) 100;
			in.bigInteger = (BigInteger) c[0];
			id++;
			surreal.create(SizedNumbers.class, new RecordId("sized_pojo", id), in);
			final Value row = surreal.query("SELECT * FROM ONLY sized_pojo:" + id).take(0);
			final SizedNumbers out = row.get(SizedNumbers.class);
			assertEquals((byte) -5, out.bytePrimitive);
			assertEquals(Byte.valueOf((byte) 100), out.byteObject);
			assertEquals(c[0], out.bigInteger);
			// Plain Java types never write a sized kind: byte is an int, and a BigInteger
			// is an int when it fits a long and a decimal otherwise.
			final Value types = surreal.query("SELECT VALUE [type::of(bytePrimitive), type::of(byteObject),"
					+ " type::of(bigInteger)] FROM ONLY sized_pojo:" + id).take(0);
			assertEquals("int", types.getArray().get(0).getString());
			assertEquals("int", types.getArray().get(1).getString());
			assertEquals(c[1], types.getArray().get(2).getString(), String.valueOf(c[0]));
		}
	}

	@Test
	void bigIntegerElementsOfArraysAreWritten() {
		try (final Surreal surreal = connect()) {
			final Value types = surreal.query("RETURN [type::of($a[0]), type::of($a[1]), $a[1]]",
					Collections.singletonMap("a", Array.of(BigInteger.valueOf(7), U64_MAX))).take(0);
			assertEquals("int", types.getArray().get(0).getString());
			assertEquals("decimal", types.getArray().get(1).getString());
			assertEquals(U64_MAX, types.getArray().get(2).getBigDecimal().toBigIntegerExact());
			// Collections bound as variables go through the object conversion.
			final Value viaList = surreal
					.query("RETURN [type::of($l[0]), type::of($l[1])]",
							Collections.singletonMap("l", java.util.Arrays.asList(BigInteger.valueOf(7), U64_MAX)))
					.take(0);
			assertEquals("int", viaList.getArray().get(0).getString());
			assertEquals("decimal", viaList.getArray().get(1).getString());
		}
	}

	// ------------------------------------------------------------------
	// Write side
	// ------------------------------------------------------------------

	@Test
	void factoriesProduceTheMatchingKind() {
		try (final Surreal surreal = connect()) {
			assertEquals("i8", typeOf(surreal, ValueMut.createI8((byte) -128)));
			assertEquals("u8", typeOf(surreal, ValueMut.createU8(255)));
			assertEquals("i16", typeOf(surreal, ValueMut.createI16((short) -32768)));
			assertEquals("u16", typeOf(surreal, ValueMut.createU16(65535)));
			assertEquals("i32", typeOf(surreal, ValueMut.createI32(Integer.MIN_VALUE)));
			assertEquals("u32", typeOf(surreal, ValueMut.createU32(4294967295L)));
			assertEquals("u64", typeOf(surreal, ValueMut.createU64(Long.MAX_VALUE)));
			assertEquals("u64", typeOf(surreal, ValueMut.createU64(U64_MAX)));
			assertEquals("f32", typeOf(surreal, ValueMut.createF32(1.5f)));
			assertEquals("f16", typeOf(surreal, ValueMut.createF16(1.5f)));
		}
	}

	@Test
	void factoriesRoundTripTheValue() {
		try (final Surreal surreal = connect()) {
			final java.lang.Object[][] cases = {{ValueMut.createI8((byte) -128), NumberType.I8, "-128"},
					{ValueMut.createU8(255), NumberType.U8, "255"}, {ValueMut.createU8(0), NumberType.U8, "0"},
					{ValueMut.createI16((short) -32768), NumberType.I16, "-32768"},
					{ValueMut.createU16(65535), NumberType.U16, "65535"},
					{ValueMut.createI32(Integer.MIN_VALUE), NumberType.I32, "-2147483648"},
					{ValueMut.createU32(4294967295L), NumberType.U32, "4294967295"},
					{ValueMut.createU64(0L), NumberType.U64, "0"},
					{ValueMut.createU64(Long.MAX_VALUE), NumberType.U64, "9223372036854775807"},
					{ValueMut.createU64(new BigInteger("9223372036854775808")), NumberType.U64, "9223372036854775808"},
					{ValueMut.createU64(U64_MAX), NumberType.U64, "18446744073709551615"}};
			for (final java.lang.Object[] c : cases) {
				final Value v = surreal.query("RETURN $v", Collections.singletonMap("v", c[0])).take(0);
				assertEquals(c[1], v.getNumberType(), (String) c[2]);
				assertEquals(new BigInteger((String) c[2]), v.getBigInteger(), (String) c[2]);
			}
			final Value f32 = surreal.query("RETURN $v", Collections.singletonMap("v", ValueMut.createF32(0.1f)))
					.take(0);
			assertEquals(NumberType.F32, f32.getNumberType());
			// f32 0.1 widens exactly, it is not the f64 0.1
			assertEquals((double) 0.1f, f32.getDouble(), 0d);
			final Value f16 = surreal.query("RETURN $v", Collections.singletonMap("v", ValueMut.createF16(65504f)))
					.take(0);
			assertEquals(NumberType.F16, f16.getNumberType());
			assertEquals(65504d, f16.getDouble(), 0d);
			// f16 rounds to the nearest representable value
			final Value rounded = surreal.query("RETURN $v", Collections.singletonMap("v", ValueMut.createF16(1.0001f)))
					.take(0);
			assertEquals(1d, rounded.getDouble(), 0d);
		}
	}

	@Test
	void factoriesPersistTheKind() {
		try (final Surreal surreal = connect()) {
			final java.util.Map<String, java.lang.Object> vars = new java.util.HashMap<>();
			vars.put("a", ValueMut.createI8((byte) 5));
			vars.put("b", ValueMut.createU32(3000000000L));
			vars.put("c", ValueMut.createF32(2.5f));
			surreal.query("CREATE persisted:1 SET a = $a, b = $b, c = $c", vars);
			final Object row = surreal.query("SELECT * FROM persisted").take(0).getArray().get(0).getObject();
			assertEquals(NumberType.I8, row.get("a").getNumberType());
			assertEquals(NumberType.U32, row.get("b").getNumberType());
			assertEquals(3000000000L, row.get("b").getLong());
			assertEquals(NumberType.F32, row.get("c").getNumberType());
			assertEquals(2.5d, row.get("c").getDouble(), 0d);
		}
	}

	@Test
	void factoriesFillTypedSchemaFields() {
		try (final Surreal surreal = connect()) {
			surreal.query("DEFINE TABLE strict SCHEMAFULL;" + "DEFINE FIELD small ON strict TYPE u8;"
					+ "DEFINE FIELD wide ON strict TYPE u64;");
			final java.util.Map<String, java.lang.Object> vars = new java.util.HashMap<>();
			vars.put("small", ValueMut.createU8(200));
			vars.put("wide", ValueMut.createU64(U64_MAX));
			surreal.query("CREATE strict:1 SET small = $small, wide = $wide", vars);
			final Object row = surreal.query("SELECT * FROM strict").take(0).getArray().get(0).getObject();
			assertEquals(NumberType.U8, row.get("small").getNumberType());
			assertEquals(U64_MAX, row.get("wide").getBigInteger());
		}
	}

	@Test
	void unsignedFactoriesValidateTheirRange() {
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU8(-1));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU8(256));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU16(-1));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU16(65536));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU32(-1L));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU32(4294967296L));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU64(-1L));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU64(BigInteger.valueOf(-1)));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createU64(U64_MAX.add(BigInteger.ONE)));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createF16(65520f));
		assertThrows(IllegalArgumentException.class, () -> ValueMut.createF16(-1e10f));
	}

	@Test
	void f16KeepsNonFiniteValues() {
		try (final Surreal surreal = connect()) {
			for (final float f : new float[]{Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN}) {
				final Value v = surreal.query("RETURN $v", Collections.singletonMap("v", ValueMut.createF16(f)))
						.take(0);
				assertEquals(NumberType.F16, v.getNumberType());
				assertEquals((double) f, v.getDouble(), 0d);
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void remoteResultsKeepTheirKindAndBoundValuesAreWidened(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "sized numbers need server 4.0+");
			assertEquals(NumberType.U8, eval(surreal, "200u8").getNumberType());
			final Value u64 = eval(surreal, "18446744073709551615u64");
			assertEquals(NumberType.U64, u64.getNumberType());
			assertEquals(U64_MAX, u64.getBigInteger());
			assertEquals(NumberType.F16, eval(surreal, "1.5f16").getNumberType());
			assertEquals(NumberType.F32, eval(surreal, "1.5f32").getNumberType());
			// The SDK sends bound sized values widened (plain CBOR has no sized kinds).
			assertEquals("int", typeOf(surreal, ValueMut.createU8(200)));
			assertEquals("decimal", typeOf(surreal, ValueMut.createU64(U64_MAX)));
			assertEquals("float", typeOf(surreal, ValueMut.createF32(1.5f)));
			// A typed schema field makes the stored kind sized again.
			surreal.query("DEFINE TABLE sized SCHEMAFULL; DEFINE FIELD a ON sized TYPE u8");
			surreal.query("CREATE sized:1 SET a = $a", Collections.singletonMap("a", ValueMut.createU8(200)));
			assertEquals(NumberType.U8, surreal.query("SELECT VALUE a FROM ONLY sized:1").take(0).getNumberType());
		}
	}

	@Test
	void existingJavaTypesStillMapToIntAndFloat() {
		try (final Surreal surreal = connect()) {
			assertEquals("int", typeOf(surreal, ValueMut.createLong(5)));
			assertEquals("float", typeOf(surreal, ValueMut.createDouble(5.5)));
			final java.util.Map<String, java.lang.Object> vars = new java.util.HashMap<>();
			vars.put("short", (short) 2);
			vars.put("int", 3);
			vars.put("long", 4L);
			vars.put("float", 5.5f);
			vars.put("double", 6.5d);
			vars.put("decimal", new java.math.BigDecimal("7.5"));
			final Value types = surreal
					.query("RETURN [type::of($short), type::of($int),"
							+ " type::of($long), type::of($float), type::of($double), type::of($decimal)]", vars)
					.take(0);
			final String[] expected = {"int", "int", "int", "float", "float", "decimal"};
			for (int i = 0; i < expected.length; i++) {
				assertEquals(expected[i], types.getArray().get(i).getString(), "index " + i);
			}
		}
	}
}
