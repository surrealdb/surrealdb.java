package com.surrealdb;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.surrealdb.pojos.ElementTypes;
import com.surrealdb.pojos.TypedCollections;

/**
 * Collection elements and map values are read as the declared element type.
 */
public class TypedCollectionTests {

	private static Surreal connect() {
		final Surreal surreal = new Surreal();
		surreal.connect("memory").useNs("test_ns").useDb("test_db");
		return surreal;
	}

	private static Value eval(final Surreal surreal, final String expression) {
		return surreal.query("RETURN " + expression).take(0);
	}

	private static TypedCollections sample() {
		final TypedCollections in = new TypedCollections();
		in.integers = Arrays.asList(BigInteger.ONE, BigInteger.valueOf(-5), new BigInteger("18446744073709551615"));
		in.dates = new HashSet<>(Arrays.asList(LocalDate.of(2020, 2, 29), LocalDate.of(1999, 12, 31)));
		in.times = Arrays.asList(LocalTime.of(1, 2, 3), LocalTime.MAX);
		in.decimals = Arrays.asList(new BigDecimal("1.50"), new BigDecimal("-0.001"), BigDecimal.TEN);
		in.decimalMap = new HashMap<>();
		in.decimalMap.put("a", new BigDecimal("12.5"));
		in.decimalMap.put("b", BigDecimal.ONE);
		in.dateMap = new HashMap<>();
		in.dateMap.put("d", LocalDate.of(2021, 3, 4));
		in.nested = Arrays.asList(Arrays.asList(BigInteger.ONE, BigInteger.TEN),
				Collections.singletonList(BigInteger.ZERO));
		in.optional = Optional.of(BigInteger.valueOf(7));
		in.bytes = new byte[]{1, 2, -3};
		in.shorts = Arrays.asList((short) 1, (short) -2);
		in.untyped = new ArrayList<>(Arrays.asList(1L, "x", 2.5));
		return in;
	}

	private static void assertSample(final TypedCollections in, final TypedCollections out) {
		assertEquals(in.integers, out.integers);
		assertEquals(in.dates, out.dates);
		assertEquals(in.times, out.times);
		assertEquals(in.decimals.size(), out.decimals.size());
		for (int i = 0; i < in.decimals.size(); i++) {
			assertEquals(0, in.decimals.get(i).compareTo(out.decimals.get(i)), out.decimals.toString());
		}
		assertEquals(0, in.decimalMap.get("a").compareTo(out.decimalMap.get("a")));
		assertEquals(0, in.decimalMap.get("b").compareTo(out.decimalMap.get("b")));
		assertEquals(in.dateMap, out.dateMap);
		assertEquals(in.nested, out.nested);
		assertEquals(in.optional, out.optional);
		assertArrayEquals(in.bytes, out.bytes);
		assertEquals(in.shorts, out.shorts);
		assertEquals(in.untyped, out.untyped);
	}

	@Test
	void embeddedRoundTrip() {
		try (final Surreal surreal = connect()) {
			final TypedCollections in = sample();
			final TypedCollections created = surreal.create(TypedCollections.class,
					new RecordId("typed_collections", 1L), in);
			assertSample(in, created);
			final TypedCollections selected = surreal.query("SELECT * FROM ONLY typed_collections:1").take(0)
					.get(TypedCollections.class);
			assertSample(in, selected);
			// The elements really are of the declared types, not just equal
			assertEquals(BigInteger.class, selected.integers.get(0).getClass());
			assertEquals(LocalDate.class, selected.dates.iterator().next().getClass());
			assertEquals(BigDecimal.class, selected.decimalMap.get("a").getClass());
		}
	}

	@Test
	void widenedFormsFillTypedCollections() {
		try (final Surreal surreal = connect()) {
			final TypedCollections out = eval(surreal,
					"{ integers: [1, 2, 3], dates: [d\"2020-01-02T00:00:00Z\"], times: [1h, 0s],"
							+ " decimals: ['1.5', 2, 3.25f, 4dec], decimalMap: { a: '1.5', b: 7 },"
							+ " dateMap: { d: d\"2020-01-02T00:00:00Z\" }, nested: [[1], [2, 3]], optional: 9,"
							+ " bytes: [1, 2, 200], shorts: [1, 2], untyped: [d\"2020-01-02T00:00:00Z\", 1h, '1.5'] }")
					.get(TypedCollections.class);
			assertEquals(Arrays.asList(BigInteger.ONE, BigInteger.valueOf(2), BigInteger.valueOf(3)), out.integers);
			assertEquals(Collections.singleton(LocalDate.of(2020, 1, 2)), out.dates);
			assertEquals(Arrays.asList(LocalTime.of(1, 0), LocalTime.MIDNIGHT), out.times);
			assertEquals(new BigDecimal("1.5"), out.decimals.get(0));
			assertEquals(BigDecimal.valueOf(2), out.decimals.get(1));
			assertEquals(new BigDecimal("3.25"), out.decimals.get(2));
			assertEquals(new BigDecimal("1.5"), out.decimalMap.get("a"));
			assertEquals(BigDecimal.valueOf(7), out.decimalMap.get("b"));
			assertEquals(LocalDate.of(2020, 1, 2), out.dateMap.get("d"));
			assertEquals(Arrays.asList(Collections.singletonList(BigInteger.ONE),
					Arrays.asList(BigInteger.valueOf(2), BigInteger.valueOf(3))), out.nested);
			assertEquals(Optional.of(BigInteger.valueOf(9)), out.optional);
			assertArrayEquals(new byte[]{1, 2, -56}, out.bytes);
			assertEquals(Arrays.asList((short) 1, (short) 2), out.shorts);
			// A List<Object> keeps the stored kinds
			assertEquals(ZonedDateTime.class, out.untyped.get(0).getClass());
			assertEquals(Duration.ofHours(1), out.untyped.get(1));
			assertEquals("1.5", out.untyped.get(2));
			// An element that does not fit the declared type is refused
			assertThrows(SurrealException.class,
					() -> eval(surreal, "{ dates: [d\"2020-01-02T00:00:01Z\"] }").get(TypedCollections.class));
			assertThrows(SurrealException.class,
					() -> eval(surreal, "{ shorts: [70000] }").get(TypedCollections.class));
			assertThrows(SurrealException.class, () -> eval(surreal, "{ times: [25h] }").get(TypedCollections.class));
		}
	}

	private static ElementTypes read(final Surreal surreal, final String object) {
		return eval(surreal, object).get(ElementTypes.class);
	}

	@Test
	void optionalCollectionsTypeTheirElements() {
		try (final Surreal surreal = connect()) {
			final ElementTypes out = read(surreal,
					"{ optionalBigIntegers: [1, 2], optionalInts: [1, 2], optionalIntSet: [3, 3, 4] }");
			assertEquals(Optional.of(Arrays.asList(BigInteger.ONE, BigInteger.valueOf(2))), out.optionalBigIntegers);
			assertEquals(Optional.of(Arrays.asList(1, 2)), out.optionalInts);
			assertEquals(Integer.class, out.optionalInts.get().get(0).getClass());
			assertEquals(Optional.of(new HashSet<>(Arrays.asList(3, 4))), out.optionalIntSet);
			assertEquals(Integer.class, out.optionalIntSet.get().iterator().next().getClass());
			assertThrows(SurrealException.class, () -> read(surreal, "{ optionalInts: [1, 2.5] }"));
		}
	}

	@Test
	void optionalElementsAndMapValuesHoldTheirType() {
		try (final Surreal surreal = connect()) {
			final ElementTypes out = read(surreal,
					"{ optionalElements: [1, null, 3], optionalMap: { a: 1, b: null } }");
			assertEquals(Arrays.asList(Optional.of(1L), Optional.<Long>empty(), Optional.of(3L)), out.optionalElements);
			assertEquals(Optional.of(1L), out.optionalMap.get("a"));
			assertEquals(Optional.<Long>empty(), out.optionalMap.get("b"));
			assertThrows(SurrealException.class, () -> read(surreal, "{ optionalElements: [1, 2.5] }"));
			assertThrows(SurrealException.class, () -> read(surreal, "{ optionalMap: { a: 'x' } }"));
		}
	}

	@Test
	void anElementOfTheWrongTypeIsRefused() {
		try (final Surreal surreal = connect()) {
			final String[] bad = {"{ ints: [1, 2.5] }", "{ longs: [1, 2.5, 3dec] }", "{ intMap: { a: 1, b: 2.5 } }",
					"{ strings: ['a', 5] }", "{ sorted: [3, 1, 1.5] }", "{ colors: ['RED'] }", "{ colors: [1] }",
					"{ ints: [1, 'x'] }", "{ optionalInts: [true] }", "{ strings: [18446744073709551615u64] }"};
			for (final String object : bad) {
				final SurrealException e = assertThrows(SurrealException.class, () -> read(surreal, object), object);
				assertTrue(e.getMessage().contains("java.lang.") || e.getMessage().contains("Color"),
						object + ": " + e.getMessage());
			}
			// What fits still converts
			final ElementTypes ok = read(surreal, "{ ints: [1, 2, 3], longs: [1, 2], intMap: { a: 1 },"
					+ " strings: ['a', 'b'], sorted: [3, 1, 2] }");
			assertEquals(Arrays.asList(1, 2, 3), ok.ints);
			assertEquals(Arrays.asList(1L, 2L), ok.longs);
			assertEquals(Integer.valueOf(1), ok.intMap.get("a"));
			assertEquals(Arrays.asList("a", "b"), ok.strings);
			assertEquals(Arrays.asList(1L, 2L, 3L), new ArrayList<>(ok.sorted));
		}
	}

	@Test
	void supertypesStillAcceptTheirElements() {
		try (final Surreal surreal = connect()) {
			final ElementTypes out = read(surreal,
					"{ numbers: [1, 2.5, 3dec, 4u8], comparables: ['a', 1], serializables: ['a', 1, 2.5],"
							+ " charSequences: ['a', 'b'], temporals: [d\"2020-01-02T00:00:00Z\"] }");
			assertEquals(4, out.numbers.size());
			assertEquals(Arrays.asList("a", 1L), out.comparables);
			assertEquals(3, out.serializables.size());
			assertEquals(Arrays.asList("a", "b"), out.charSequences);
			assertEquals(ZonedDateTime.class, out.temporals.get(0).getClass());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void remoteRoundTrip(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "typed collections need server 4.0+");
			final TypedCollections in = sample();
			final TypedCollections created = surreal.create(TypedCollections.class,
					new RecordId("typed_collections_remote", 1L), in);
			assertSample(in, created);
			final TypedCollections selected = surreal.query("SELECT * FROM ONLY typed_collections_remote:1").take(0)
					.get(TypedCollections.class);
			assertSample(in, selected);
		}
	}

}
