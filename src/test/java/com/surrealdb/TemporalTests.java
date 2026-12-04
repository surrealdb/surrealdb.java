package com.surrealdb;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.surrealdb.pojos.InstantTargets;
import com.surrealdb.pojos.TemporalHolder;
import com.surrealdb.pojos.UntypedHolder;

/**
 * The SurrealDB 4.0 temporal kinds: date, time, timestamp and interval, next to
 * the historical datetime and duration.
 */
public class TemporalTests {

	private static Surreal connect() {
		final Surreal surreal = new Surreal();
		surreal.connect("memory").useNs("test_ns").useDb("test_db");
		return surreal;
	}

	private static Value eval(final Surreal surreal, final String expression) {
		return surreal.query("RETURN " + expression).take(0);
	}

	private static Value bound(final Surreal surreal, final String expression, final ValueMut value) {
		return surreal.query("RETURN " + expression, Collections.singletonMap("v", value)).take(0);
	}

	private static String typeOf(final Surreal surreal, final ValueMut value) {
		return bound(surreal, "type::of($v)", value).getString();
	}

	// ------------------------------------------------------------------
	// Read side: SurrealQL literals and casts
	// ------------------------------------------------------------------

	@Test
	void readDate() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "pd\"2020-02-29\"");
			assertTrue(v.isDate());
			assertFalse(v.isDateTime());
			assertFalse(v.isTimestamp());
			assertEquals(LocalDate.of(2020, 2, 29), v.getDate());
			assertEquals(LocalDate.of(1969, 12, 31), eval(surreal, "<date> \"1969-12-31\"").getDate());
			assertEquals(LocalDate.of(1970, 1, 1), eval(surreal, "<date> \"1970-01-01\"").getDate());
			assertEquals(LocalDate.of(-1, 1, 1), eval(surreal, "<date> \"-0001-01-01\"").getDate());
			assertEquals("date", eval(surreal, "type::of(pd\"2020-02-29\")").getString());
		}
	}

	@Test
	void readTime() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "pt\"12:34:56.789123456\"");
			assertTrue(v.isTime());
			assertFalse(v.isDuration());
			assertEquals(LocalTime.of(12, 34, 56, 789_123_456), v.getTime());
			assertEquals(LocalTime.MIDNIGHT, eval(surreal, "<time> \"00:00:00\"").getTime());
			assertEquals(LocalTime.MAX, eval(surreal, "<time> \"23:59:59.999999999\"").getTime());
			assertEquals("time", eval(surreal, "type::of(pt\"01:02:03\")").getString());
		}
	}

	@Test
	void readTimeAtTwentyFourHoursThrows() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "<time> \"24:00:00\"");
			assertTrue(v.isTime());
			final SurrealException e = assertThrows(SurrealException.class, v::getTime);
			assertTrue(e.getMessage().contains("24:00:00"), e.getMessage());
			// The text form still works, and so does a POJO read, which fails the same way
			assertTrue(v.toString().contains("24:00:00"), v.toString());
			assertThrows(SurrealException.class,
					() -> eval(surreal, "{ time: <time> \"24:00:00\" }").get(TemporalHolder.class));
		}
	}

	@Test
	void readTimestamp() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "ts\"2020-01-02T03:04:05.123456789\"");
			assertTrue(v.isTimestamp());
			assertFalse(v.isDateTime());
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5, 123_456_789), v.getTimestamp());
			assertEquals(LocalDateTime.of(1969, 12, 31, 23, 59, 59),
					eval(surreal, "<timestamp> \"1969-12-31T23:59:59\"").getTimestamp());
			assertEquals("timestamp", eval(surreal, "type::of(ts\"2020-01-01T00:00:00\")").getString());
			// A datetime is not a timestamp, and the other way around
			assertTrue(eval(surreal, "d\"2020-01-01T00:00:00Z\"").isDateTime());
			assertFalse(eval(surreal, "d\"2020-01-01T00:00:00Z\"").isTimestamp());
		}
	}

	@Test
	void readInterval() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "<interval> \"P1Y2M3DT4H5M6.5S\"");
			assertTrue(v.isInterval());
			assertFalse(v.isDuration());
			assertEquals(new Interval(14, 3, 4 * 3_600_000_000L + 5 * 60_000_000L + 6_500_000L), v.getInterval());
			assertEquals("interval", eval(surreal, "type::of(<interval> \"P1M\")").getString());
			assertEquals(new Interval(-1, 2, -3 * 3_600_000_000L),
					eval(surreal, "<interval> \"-1 month 2 days -3 hours\"").getInterval());
			assertEquals(new Interval(0, 0, 0), eval(surreal, "<interval> \"0 seconds\"").getInterval());
			assertEquals(new Interval(0, 1, 1_500_000L),
					eval(surreal, "<interval> \"1 day 1.5 seconds\"").getInterval());
			// Months and days stay apart: nothing is folded into the other
			assertEquals(new Interval(1, 0, 0), eval(surreal, "<interval> \"1 month\"").getInterval());
			assertEquals(new Interval(0, 30, 0), eval(surreal, "<interval> \"30 days\"").getInterval());
			assertNotEquals(new Interval(1, 0, 0), new Interval(0, 30, 0));
		}
	}

	@Test
	void temporalKindsAreDistinct() {
		try (final Surreal surreal = connect()) {
			final Value[] values = {eval(surreal, "pd\"2020-01-01\""), eval(surreal, "pt\"01:02:03\""),
					eval(surreal, "ts\"2020-01-01T00:00:00\""), eval(surreal, "<interval> \"P1M\""),
					eval(surreal, "d\"2020-01-01T00:00:00Z\""), eval(surreal, "5m")};
			for (int i = 0; i < values.length; i++) {
				final boolean[] is = {values[i].isDate(), values[i].isTime(), values[i].isTimestamp(),
						values[i].isInterval(), values[i].isDateTime(), values[i].isDuration()};
				for (int k = 0; k < is.length; k++) {
					assertEquals(i == k, is[k], "value " + i + " kind " + k);
				}
			}
		}
	}

	// ------------------------------------------------------------------
	// Edge cases: range, signs, precision
	// ------------------------------------------------------------------

	@Test
	void dateRangeAndInfinity() {
		try (final Surreal surreal = connect()) {
			// The finite extremes round trip
			for (final LocalDate d : new LocalDate[]{LocalDate.of(-262143, 1, 2), LocalDate.of(262142, 12, 30),
					LocalDate.of(-4712, 1, 1), LocalDate.of(1, 1, 1), LocalDate.of(1969, 12, 31)}) {
				{
					final ValueMut in = ValueMut.createDate(d);
					final Value out = bound(surreal, "$v", in);
					assertTrue(out.isDate(), d.toString());
					assertEquals(d, out.getDate());
				}
			}
			// The first and last day of the range stand for -infinity and infinity: refused
			// on write, and read back as those days.
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.of(262142, 12, 31)));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.of(-262143, 1, 1)));
			assertEquals(LocalDate.of(262142, 12, 31), eval(surreal, "<date> \"infinity\"").getDate());
			assertEquals(LocalDate.of(-262143, 1, 1), eval(surreal, "<date> \"-infinity\"").getDate());
			// Out of SurrealDB's range, but valid for Java
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.of(262143, 1, 1)));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.of(-262144, 12, 31)));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.MAX));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createDate(LocalDate.MIN));
		}
	}

	@Test
	void timeRange() {
		try (final Surreal surreal = connect()) {
			for (final LocalTime t : new LocalTime[]{LocalTime.MIDNIGHT, LocalTime.NOON, LocalTime.MAX,
					LocalTime.of(0, 0, 0, 1), LocalTime.of(23, 59, 59, 999_999_999)}) {
				{
					final ValueMut in = ValueMut.createTime(t);
					final Value out = bound(surreal, "$v", in);
					assertTrue(out.isTime(), t.toString());
					assertEquals(t, out.getTime());
				}
			}
		}
	}

	@Test
	void timestampRangeAndPrecision() {
		try (final Surreal surreal = connect()) {
			for (final LocalDateTime t : new LocalDateTime[]{LocalDateTime.of(1969, 12, 31, 23, 59, 59, 999_999_999),
					LocalDateTime.of(1970, 1, 1, 0, 0), LocalDateTime.of(1600, 2, 29, 12, 0, 0, 1),
					LocalDateTime.of(-262143, 1, 1, 0, 0, 0, 1),
					LocalDateTime.of(262142, 12, 31, 23, 59, 59, 999_999_998)}) {
				{
					final ValueMut in = ValueMut.createTimestamp(t);
					final Value out = bound(surreal, "$v", in);
					assertTrue(out.isTimestamp(), t.toString());
					assertEquals(t, out.getTimestamp());
				}
			}
			// The first and last instants of the range stand for the infinities
			assertThrows(IllegalArgumentException.class,
					() -> ValueMut.createTimestamp(LocalDateTime.of(262142, 12, 31, 23, 59, 59, 999_999_999)));
			assertThrows(IllegalArgumentException.class,
					() -> ValueMut.createTimestamp(LocalDateTime.of(-262143, 1, 1, 0, 0)));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createTimestamp(LocalDateTime.MAX));
			assertThrows(IllegalArgumentException.class, () -> ValueMut.createTimestamp(LocalDateTime.MIN));
			assertEquals(LocalDateTime.of(262142, 12, 31, 23, 59, 59, 999_999_999),
					eval(surreal, "<timestamp> \"infinity\"").getTimestamp());
			assertEquals(LocalDateTime.of(-262143, 1, 1, 0, 0),
					eval(surreal, "<timestamp> \"-infinity\"").getTimestamp());
		}
	}

	@Test
	void intervalExtremesAndText() {
		try (final Surreal surreal = connect()) {
			final Interval[] intervals = {new Interval(0, 0, 0), new Interval(-1, 2, -3_600_000_000L),
					new Interval(14, -3, 1_500_000L), new Interval(-25, 0, 0), new Interval(0, 0, -1),
					new Interval(0, 0, 61_000_001L), new Interval(Integer.MIN_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE),
					new Interval(Integer.MAX_VALUE, Integer.MIN_VALUE, Long.MIN_VALUE)};
			for (final Interval i : intervals) {
				{
					final ValueMut in = ValueMut.createInterval(i);
					final Value out = bound(surreal, "$v", in);
					assertTrue(out.isInterval(), i.toString());
					assertEquals(i, out.getInterval());
					assertEquals(i.hashCode(), out.getInterval().hashCode());
					// The text matches what SurrealDB prints for the same interval
					assertEquals(bound(surreal, "<string> $v", in).getString(), i.toString());
				}
			}
		}
	}

	@Test
	void intervalParseIsTheInverseOfToString() {
		final Interval[] intervals = {new Interval(0, 0, 0), new Interval(-1, 2, -3_600_000_000L),
				new Interval(14, -3, 1_500_000L), new Interval(-25, 0, 0), new Interval(0, 0, -1),
				new Interval(0, 0, 61_000_001L), new Interval(Integer.MIN_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE),
				new Interval(Integer.MAX_VALUE, Integer.MIN_VALUE, Long.MIN_VALUE), new Interval(0, 0, -500_000L),
				new Interval(12, 0, 0), new Interval(-12, 1, 3_599_999_999L)};
		for (final Interval i : intervals) {
			assertEquals(i, Interval.parse(i.toString()), i.toString());
		}
		assertEquals(new Interval(14, 3, 14_706_500_000L), Interval.parse("P1Y2M3DT4H5M6.5S"));
		assertEquals(new Interval(-1, 2, -3_000_000L), Interval.parse("P-1M2DT-3S"));
		assertEquals(new Interval(0, 0, -500_000L), Interval.parse("PT-0.5S"));
		assertEquals(new Interval(0, 0, 120_000_000L), Interval.parse("PT2M"));
		for (final String junk : new String[]{"", "P", "PT", "P1DT", "1M", "p1m", "P1W", "P+1M", "P1.5M", "P1S", "PT1D",
				"P1M1Y", "PT1.1234567S", "PT1.S", "P1M ", " P1M", "P99999999999M", "PT9223372036854775807H", "nonsense",
				"1 month"}) {
			assertThrows(IllegalArgumentException.class, () -> Interval.parse(junk), "'" + junk + "'");
		}
		assertThrows(IllegalArgumentException.class, () -> Interval.parse(null));
	}

	@Test
	void intervalParseBoundsEachDigitRun() {
		final char[] digits = new char[1_000_000];
		java.util.Arrays.fill(digits, '9');
		final String run = new String(digits);
		for (final String junk : new String[]{"P" + run + "M", "P-" + run + "D", "PT" + run + "S", "PT" + run + "H",
				"P" + run, "P1M" + run, "PT0." + run + "S", "P12345678901Y", "PT12345678901H", "PT12345678901M",
				"PT99999999999999999999S"}) {
			SizedNumberTests.failsFast(IllegalArgumentException.class, () -> Interval.parse(junk));
		}
		// The longest runs that are accepted still parse
		assertEquals(new Interval(Integer.MAX_VALUE, 0, 0), Interval.parse("P178956970Y7M"));
		assertEquals(new Interval(0, Integer.MAX_VALUE, 0), Interval.parse("P2147483647D"));
		assertEquals(new Interval(0, 0, 1_000_000L * 9_223_372_036_854L), Interval.parse("PT9223372036854S"));
	}

	@Test
	void typedFieldsAreStrictAboutWidenedForms() {
		try (final Surreal surreal = connect()) {
			// A datetime fills a LocalDate field only at midnight UTC
			assertEquals(LocalDate.of(2020, 1, 2),
					eval(surreal, "{ date: d\"2020-01-02T00:00:00Z\" }").get(TemporalHolder.class).date);
			for (final String bad : new String[]{"d\"2020-01-02T00:00:01Z\"", "d\"2020-01-02T00:00:00.000000001Z\"",
					"d\"2020-01-02T00:00:00+01:00\""}) {
				final Value v = eval(surreal, "{ date: " + bad + " }");
				final SurrealException e = assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class), bad);
				assertTrue(e.getMessage().contains("time part"), e.getMessage());
			}
			// A duration fills a LocalTime field from 0 up to, not including, 24 hours
			assertEquals(LocalTime.of(23, 59, 59, 999_999_999),
					eval(surreal, "{ time: 23h59m59s999ms999µs999ns }").get(TemporalHolder.class).time);
			assertEquals(LocalTime.MIDNIGHT, eval(surreal, "{ time: 0s }").get(TemporalHolder.class).time);
			for (final String bad : new String[]{"25h", "24h", "1d"}) {
				final Value v = eval(surreal, "{ time: " + bad + " }");
				assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class), bad);
			}
			// A string fills an Interval or Period field when it is the ISO form
			assertEquals(new Interval(-1, 2, -3_000_000L),
					eval(surreal, "{ interval: 'P-1M2DT-3S' }").get(TemporalHolder.class).interval);
			assertEquals(Period.of(1, 2, 2), eval(surreal, "{ period: 'P1Y2M2D' }").get(TemporalHolder.class).period);
			for (final String bad : new String[]{"'nonsense'", "'1 month'", "'P1M1Y'", "''"}) {
				final Value v = eval(surreal, "{ interval: " + bad + " }");
				assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class), bad);
				final Value p = eval(surreal, "{ period: " + bad + " }");
				assertThrows(SurrealException.class, () -> p.get(TemporalHolder.class), bad);
			}
			// ...and a Period field still refuses a time part
			final Value withTime = eval(surreal, "{ period: 'P1MT1S' }");
			assertThrows(SurrealException.class, () -> withTime.get(TemporalHolder.class));
			// Untyped reads are left alone: a datetime, a duration and a string stay what
			// they are
			final UntypedHolder untyped = eval(surreal,
					"{ map: { dt: d\"2020-01-02T00:00:00Z\", du: 5h, s: 'P1M' }, list: [] }").get(UntypedHolder.class);
			assertEquals(java.time.ZonedDateTime.class, untyped.map.get("dt").getClass());
			assertEquals(Duration.ofHours(5), untyped.map.get("du"));
			assertEquals("P1M", untyped.map.get("s"));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void remotePojoRoundTrip(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "temporal kinds need server 4.0+");
			final TemporalHolder in = sample();
			// The SDK sent widened forms, and the typed fields still read them back
			final TemporalHolder created = surreal.create(TemporalHolder.class,
					new RecordId("temporal_remote_pojo", 1L), in);
			assertRoundTrip(in, created);
			final TemporalHolder selected = surreal.query("SELECT * FROM ONLY temporal_remote_pojo:1").take(0)
					.get(TemporalHolder.class);
			assertRoundTrip(in, selected);
			// A date at the edge of the range and a time at the end of the day
			final TemporalHolder edge = new TemporalHolder();
			edge.date = LocalDate.of(-262143, 1, 2);
			edge.time = LocalTime.MAX;
			edge.timestamp = LocalDateTime.of(262142, 12, 31, 23, 59, 59, 999_999_998);
			edge.interval = new Interval(Integer.MIN_VALUE, Integer.MAX_VALUE, Long.MIN_VALUE);
			edge.period = Period.of(0, 0, 0);
			surreal.create(TemporalHolder.class, new RecordId("temporal_remote_pojo", 2L), edge);
			final TemporalHolder edgeBack = surreal.query("SELECT * FROM ONLY temporal_remote_pojo:2").take(0)
					.get(TemporalHolder.class);
			assertEquals(edge.date, edgeBack.date);
			assertEquals(edge.time, edgeBack.time);
			assertEquals(edge.timestamp, edgeBack.timestamp);
			assertEquals(edge.interval, edgeBack.interval);
			assertEquals(edge.period, edgeBack.period);
			// A bound timestamp is stored as a datetime and comes back as the same
			// LocalDateTime
			final LocalDateTime ts = LocalDateTime.of(1969, 7, 20, 20, 17, 40, 123_456_789);
			final TemporalHolder fromTimestamp = surreal
					.query("CREATE temporal_remote_pojo:3 SET timestamp = $ts" + " RETURN AFTER",
							Collections.singletonMap("ts", ValueMut.createTimestamp(ts)))
					.take(0).getArray().get(0).get(TemporalHolder.class);
			assertEquals(ts, fromTimestamp.timestamp);
			final TemporalHolder selectedTimestamp = surreal.query("SELECT * FROM ONLY temporal_remote_pojo:3").take(0)
					.get(TemporalHolder.class);
			assertEquals(ts, selectedTimestamp.timestamp);
		}
	}

	private static void assertRoundTrip(final TemporalHolder in, final TemporalHolder out) {
		assertEquals(in.date, out.date);
		assertEquals(in.time, out.time);
		assertEquals(in.timestamp, out.timestamp);
		assertEquals(in.interval, out.interval);
		// The period comes back normalised: the months are folded into years
		assertEquals(in.period.normalized(), out.period);
	}

	@Test
	void intervalConversions() {
		final Interval i = new Interval(14, -3, -1_500_000L);
		assertEquals(Period.of(0, 14, -3), i.toPeriod());
		assertEquals(Duration.ofMillis(-1500), i.toDuration());
		assertEquals(new Interval(1, 2, 3), Interval.of(1, 2, 3));
		assertEquals(1, new Interval(1, 2, 3).getMonths());
		assertEquals(2, new Interval(1, 2, 3).getDays());
		assertEquals(3L, new Interval(1, 2, 3).getMicros());
		assertEquals("PT0S", new Interval(0, 0, 0).toString());
		assertEquals("P1Y2M3DT4H5M6.5S", new Interval(14, 3, 14_706_500_000L).toString());
	}

	// ------------------------------------------------------------------
	// Write side: ValueMut and POJOs
	// ------------------------------------------------------------------

	@Test
	void valueMutKinds() {
		try (final Surreal surreal = connect()) {
			{
				final ValueMut v = ValueMut.createDate(LocalDate.of(2020, 5, 6));
				assertEquals("date", typeOf(surreal, v));
			}
			{
				final ValueMut v = ValueMut.createTime(LocalTime.of(7, 8, 9));
				assertEquals("time", typeOf(surreal, v));
			}
			{
				final ValueMut v = ValueMut.createTimestamp(LocalDateTime.of(2020, 5, 6, 7, 8, 9));
				assertEquals("timestamp", typeOf(surreal, v));
			}
			{
				final ValueMut v = ValueMut.createInterval(new Interval(1, 2, 3));
				assertEquals("interval", typeOf(surreal, v));
			}
			// The historical LocalDateTime write is unchanged: a datetime read as UTC
			{
				final ValueMut v = ValueMut.createDatetime(LocalDateTime.of(2020, 5, 6, 7, 8, 9));
				assertEquals("datetime", typeOf(surreal, v));
			}
		}
	}

	private static TemporalHolder sample() {
		final TemporalHolder h = new TemporalHolder();
		h.date = LocalDate.of(1969, 7, 20);
		h.time = LocalTime.of(20, 17, 40, 123_456_789);
		h.timestamp = LocalDateTime.of(1969, 7, 20, 20, 17, 40, 123_456_789);
		h.interval = new Interval(-1, 2, -3_000_000L);
		h.period = Period.of(1, 14, -5);
		return h;
	}

	@Test
	void aTimestampFillsInstantFieldsAsUtcAndATimeFillsADuration() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "{ instant: ts\"2020-01-02T03:04:05.123456789\","
					+ " zoned: ts\"2020-01-02T03:04:05.123456789\", offset: ts\"2020-01-02T03:04:05.123456789\","
					+ " date: ts\"2020-01-02T03:04:05.123\", sqlTimestamp: ts\"2020-01-02T03:04:05.123\","
					+ " duration: <time> \"01:02:03.5\" }");
			final InstantTargets out = v.get(InstantTargets.class);
			final Instant instant = Instant.parse("2020-01-02T03:04:05.123456789Z");
			assertEquals(instant, out.instant);
			assertEquals(instant.atZone(java.time.ZoneId.of("UTC")), out.zoned);
			assertEquals(instant.atOffset(java.time.ZoneOffset.UTC), out.offset);
			assertEquals(java.util.Date.from(Instant.parse("2020-01-02T03:04:05.123Z")), out.date);
			assertEquals(java.sql.Timestamp.from(Instant.parse("2020-01-02T03:04:05.123Z")), out.sqlTimestamp);
			assertEquals(Duration.ofHours(1).plusMinutes(2).plusSeconds(3).plusMillis(500), out.duration);
			// A time at midnight is a zero duration, and the end of the day is kept
			assertEquals(Duration.ZERO,
					eval(surreal, "{ duration: <time> \"00:00:00\" }").get(InstantTargets.class).duration);
			assertEquals(Duration.ofNanos(LocalTime.MAX.toNanoOfDay()),
					eval(surreal, "{ duration: <time> \"23:59:59.999999999\" }").get(InstantTargets.class).duration);
			// Typed collections and maps take the same conversions
			final Value list = eval(surreal, "[ts\"2020-01-02T03:04:05\"]");
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), list.getArray().get(0).getTimestamp());
		}
	}

	@Test
	void aTimestampMatchesADatetimeAndFillsADateAtMidnight() {
		try (final Surreal surreal = connect()) {
			final InstantTargets fromTimestamp = eval(surreal, "{ zoned: ts\"2020-01-02T03:04:05\" }")
					.get(InstantTargets.class);
			final InstantTargets fromDatetime = eval(surreal, "{ zoned: d\"2020-01-02T03:04:05Z\" }")
					.get(InstantTargets.class);
			// The same instant is the same value, zone included
			assertEquals(fromDatetime.zoned, fromTimestamp.zoned);
			assertEquals(fromDatetime.zoned.getZone(), fromTimestamp.zoned.getZone());
			assertEquals(LocalDate.of(2020, 1, 2),
					eval(surreal, "{ date: ts\"2020-01-02T00:00:00\" }").get(TemporalHolder.class).date);
			for (final String bad : new String[]{"ts\"2020-01-02T00:00:01\"", "ts\"2020-01-02T00:00:00.000000001\""}) {
				final Value v = eval(surreal, "{ date: " + bad + " }");
				final SurrealException e = assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class), bad);
				assertTrue(e.getMessage().contains("time part"), e.getMessage());
			}
		}
	}

	@Test
	void anIntervalFillsANormalisedPeriod() {
		try (final Surreal surreal = connect()) {
			final TemporalHolder out = bound(surreal, "{ period: $v }", ValueMut.createInterval(new Interval(14, 3, 0)))
					.get(TemporalHolder.class);
			assertEquals(Period.of(1, 2, 3), out.period);
			assertEquals(Period.of(0, 14, 3).normalized(), out.period);
			// Period.of(1, 2, 3) is written as 14 months and 3 days and round-trips equal
			final TemporalHolder in = new TemporalHolder();
			in.period = Period.of(1, 2, 3);
			final TemporalHolder created = surreal.create(TemporalHolder.class, new RecordId("period_round_trip", 1L),
					in);
			assertEquals(in.period, created.period);
			assertEquals(in.period,
					surreal.query("SELECT * FROM ONLY period_round_trip:1").take(0).get(TemporalHolder.class).period);
			// The Interval itself keeps the months unfolded
			assertEquals(Period.of(0, 14, 3), new Interval(14, 3, 0).toPeriod());
			assertEquals(Period.of(-1, -2, 3),
					bound(surreal, "{ period: $v }", ValueMut.createInterval(new Interval(-14, 3, 0)))
							.get(TemporalHolder.class).period);
		}
	}

	@Test
	void intervalParseErrorsDoNotEchoALongInput() {
		final char[] letters = new char[100_000];
		java.util.Arrays.fill(letters, 'x');
		final String junk = new String(letters);
		final IllegalArgumentException parse = assertThrows(IllegalArgumentException.class, () -> Interval.parse(junk));
		assertTrue(parse.getMessage().length() < 300, parse.getMessage());
		try (final Surreal surreal = connect()) {
			final Value v = surreal.query("RETURN { interval: $v, period: $v }",
					Collections.singletonMap("v", ValueMut.createString(junk))).take(0);
			final SurrealException e = assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class));
			assertTrue(e.getMessage().length() < 400, e.getMessage());
			assertTrue(e.getMessage().contains("100000 characters"), e.getMessage());
		}
	}

	@Test
	void aValueOfTheWrongKindIsReportedWithTheFieldName() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "{ date: 'not a date' }");
			final SurrealException e = assertThrows(SurrealException.class, () -> v.get(TemporalHolder.class));
			assertTrue(e.getMessage().contains("'date'"), e.getMessage());
			assertTrue(e.getMessage().contains("java.time.LocalDate"), e.getMessage());
			assertTrue(e.getMessage().contains("string"), e.getMessage());
		}
	}

	@Test
	void pojoFieldsRoundTripEmbedded() {
		try (final Surreal surreal = connect()) {
			pojoFieldsRoundTrip(surreal);
		}
	}

	private static void pojoFieldsRoundTrip(final Surreal surreal) {
		final TemporalHolder in = sample();
		surreal.create(TemporalHolder.class, new RecordId("temporal_pojo", 1L), in);
		final Value kinds = surreal.query("SELECT type::of(date) AS date, type::of(time) AS time,"
				+ " type::of(timestamp) AS timestamp, type::of(interval) AS interval, type::of(period) AS period"
				+ " FROM ONLY temporal_pojo:1").take(0);
		final KindsHolder kindsHolder = kinds.get(KindsHolder.class);
		assertEquals("date", kindsHolder.date);
		assertEquals("time", kindsHolder.time);
		// A LocalDateTime field is written as a datetime, never as a timestamp
		assertEquals("datetime", kindsHolder.timestamp);
		assertEquals("interval", kindsHolder.interval);
		assertEquals("interval", kindsHolder.period);
		final Value row = surreal.query("SELECT date, time, timestamp, interval FROM ONLY temporal_pojo:1").take(0);
		final TemporalHolder out = row.get(TemporalHolder.class);
		assertEquals(in.date, out.date);
		assertEquals(in.time, out.time);
		// A datetime reads back into a LocalDateTime as UTC
		assertEquals(in.timestamp, out.timestamp);
		assertEquals(in.interval, out.interval);
		// The period was stored as 26 months and -5 days: it reads back as the same
		// span
		final TemporalHolder periodRow = surreal.query("SELECT period FROM ONLY temporal_pojo:1").take(0)
				.get(TemporalHolder.class);
		assertEquals(Period.of(2, 2, -5), periodRow.period);
	}

	@Test
	void readmeExample() {
		try (final Surreal driver = connect()) {
			final Map<String, java.lang.Object> params = new java.util.HashMap<>();
			params.put("day", LocalDate.of(2026, 12, 3));
			params.put("at", LocalTime.of(9, 30));
			params.put("every", new Interval(1, 0, 0));
			params.put("seen", ValueMut.createTimestamp(LocalDateTime.of(2026, 12, 3, 9, 30)));
			driver.query("CREATE event:1 SET day = $day, at = $at, every = $every, seen = $seen", params);
			final Value row = driver.query("SELECT * FROM event:1").take(0).getArray().get(0);
			assertEquals("2026-12-03", row.getObject().get("day").getDate().toString());
			assertEquals("09:30", row.getObject().get("at").getTime().toString());
			assertEquals("P1M", row.getObject().get("every").getInterval().toString());
			assertEquals("2026-12-03T09:30", row.getObject().get("seen").getTimestamp().toString());
		}
	}

	@Test
	void periodFieldsAndIntervals() {
		try (final Surreal surreal = connect()) {
			// A Period is written as months (years count as twelve) and days, no
			// microseconds
			final TemporalHolder in = new TemporalHolder();
			in.period = Period.of(2, 3, -4);
			surreal.create(TemporalHolder.class, new RecordId("period_pojo", 1L), in);
			assertEquals("interval", surreal.query("RETURN type::of(period_pojo:1.period)").take(0).getString());
			assertEquals(new Interval(27, -4, 0), surreal.query("RETURN period_pojo:1.period").take(0).getInterval());
			assertEquals(Period.of(2, 3, -4),
					surreal.query("SELECT period FROM ONLY period_pojo:1").take(0).get(TemporalHolder.class).period);
			// An interval with a time part cannot be a Period
			final Value withTime = eval(surreal, "{ period: <interval> \"1 month 2 hours\" }");
			final SurrealException e = assertThrows(SurrealException.class, () -> withTime.get(TemporalHolder.class));
			assertTrue(e.getMessage().contains("Period"), e.getMessage());
			// ...but it reads as an Interval
			assertEquals(new Interval(1, 0, 7_200_000_000L),
					eval(surreal, "{ interval: <interval> \"1 month 2 hours\" }").get(TemporalHolder.class).interval);
			// Years that overflow the months of an interval
			assertThrows(IllegalArgumentException.class,
					() -> ValueBoxing.boxPeriod(Period.ofYears(Integer.MAX_VALUE)));
		}
	}

	@Test
	void temporalValuesInArraysAndMaps() {
		try (final Surreal surreal = connect()) {
			final Array array = Array.of(LocalDate.of(2020, 1, 2), LocalTime.of(3, 4, 5), new Interval(1, 2, 3),
					Period.of(1, 2, 3), LocalDateTime.of(2020, 1, 2, 3, 4, 5));
			final Value kinds = surreal.query("RETURN $v.map(|$x| type::of($x))",
					Collections.singletonMap("v", ValueMut.createArray(array))).take(0);
			final Value read = surreal.query("RETURN $v", Collections.singletonMap("v", ValueMut.createArray(array)))
					.take(0);
			assertEquals("['date', 'time', 'interval', 'interval', 'datetime']", kinds.toString());
			assertEquals(LocalDate.of(2020, 1, 2), read.getArray().get(0).getDate());
			assertEquals(LocalTime.of(3, 4, 5), read.getArray().get(1).getTime());
			assertEquals(new Interval(1, 2, 3), read.getArray().get(2).getInterval());
			assertEquals(new Interval(14, 3, 0), read.getArray().get(3).getInterval());
			final Map<String, java.lang.Object> map = new LinkedHashMap<>();
			map.put("date", LocalDate.of(1999, 12, 31));
			map.put("time", LocalTime.NOON);
			map.put("interval", new Interval(0, 1, 0));
			final Value v = surreal.query("RETURN $v", Collections.singletonMap("v", map)).take(0);
			final TemporalHolder holder = v.get(TemporalHolder.class);
			assertEquals(LocalDate.of(1999, 12, 31), holder.date);
			assertEquals(LocalTime.NOON, holder.time);
			assertEquals(new Interval(0, 1, 0), holder.interval);
		}
	}

	@Test
	void untypedReadReturnsJavaTimeObjects() {
		try (final Surreal surreal = connect()) {
			final Value v = eval(surreal, "{ map: { d: pd\"2020-01-02\", t: pt\"03:04:05\","
					+ " ts: ts\"2020-01-02T03:04:05\", i: <interval> \"P1M2D\", dt: d\"2020-01-02T03:04:05Z\" },"
					+ " list: [pd\"2020-01-02\", pt\"03:04:05\", ts\"2020-01-02T03:04:05\", <interval> \"P1M2D\"] }");
			final UntypedHolder holder = v.get(UntypedHolder.class);
			assertEquals(LocalDate.of(2020, 1, 2), holder.map.get("d"));
			assertEquals(LocalTime.of(3, 4, 5), holder.map.get("t"));
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), holder.map.get("ts"));
			assertEquals(new Interval(1, 2, 0), holder.map.get("i"));
			assertEquals(java.time.ZonedDateTime.class, holder.map.get("dt").getClass());
			assertEquals(LocalDate.of(2020, 1, 2), holder.list.get(0));
			assertEquals(LocalTime.of(3, 4, 5), holder.list.get(1));
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), holder.list.get(2));
			assertEquals(new Interval(1, 2, 0), holder.list.get(3));
		}
	}

	@Test
	void dateTimeStillReadsIntoLocalDateTime() {
		try (final Surreal surreal = connect()) {
			final TemporalHolder holder = eval(surreal, "{ timestamp: d\"2020-01-02T03:04:05Z\" }")
					.get(TemporalHolder.class);
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), holder.timestamp);
		}
	}

	// ------------------------------------------------------------------
	// Remote servers
	// ------------------------------------------------------------------

	/**
	 * What happens over a remote connection (ws or http) to the new kinds: results
	 * keep date, time, timestamp and interval, but the SDK writes its requests in
	 * plain CBOR, which has no form for them, so a value that is bound to a query
	 * is sent widened: a date and a timestamp as a datetime, a time as a duration,
	 * an interval as its ISO 8601 string. A cast in the query restores the date,
	 * the timestamp and the interval, and a typed field coerces a datetime into a
	 * date or timestamp; a time cannot be cast from a duration, so bind its text
	 * and cast that.
	 */
	@ParameterizedTest
	@ValueSource(strings = {"ws", "http"})
	void remoteServerWidensBoundTemporalValues(final String protocol) {
		final String url = protocol.equals("ws") ? TestServer.WS_URL : TestServer.HTTP_URL;
		try (final Surreal surreal = TestServer.connect(url)) {
			Assumptions.assumeTrue(Surreal.atLeast(surreal.version(), 4, 0), "temporal kinds need server 4.0+");
			// Results keep their kind
			final Value literals = surreal.query(
					"RETURN [pd\"2020-01-02\", pt\"03:04:05\"," + " ts\"2020-01-02T03:04:05\", <interval> \"P1M2D\"]")
					.take(0);
			assertEquals(LocalDate.of(2020, 1, 2), literals.getArray().get(0).getDate());
			assertEquals(LocalTime.of(3, 4, 5), literals.getArray().get(1).getTime());
			assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5), literals.getArray().get(2).getTimestamp());
			assertEquals(new Interval(1, 2, 0), literals.getArray().get(3).getInterval());

			final Map<String, ValueMut> vars = new LinkedHashMap<>();
			vars.put("d", ValueMut.createDate(LocalDate.of(1969, 7, 20)));
			vars.put("t", ValueMut.createTime(LocalTime.of(20, 17, 40, 123_456_789)));
			vars.put("ts", ValueMut.createTimestamp(LocalDateTime.of(1969, 7, 20, 20, 17, 40, 123_456_789)));
			vars.put("i", ValueMut.createInterval(new Interval(-1, 2, -3_000_000L)));
			final Value widened = surreal
					.query("RETURN [type::of($d), type::of($t), type::of($ts), type::of($i)]", vars).take(0);
			assertEquals("['datetime', 'duration', 'datetime', 'string']", widened.toString());
			final Value values = surreal.query("RETURN [$d, $t, $ts, $i]", vars).take(0);
			assertEquals(LocalDate.of(1969, 7, 20), values.getArray().get(0).getDateTime().toLocalDate());
			assertEquals(Duration.ofHours(20).plusMinutes(17).plusSeconds(40).plusNanos(123_456_789),
					values.getArray().get(1).getDuration());
			assertEquals(LocalDateTime.of(1969, 7, 20, 20, 17, 40, 123_456_789),
					values.getArray().get(2).getDateTime().toLocalDateTime());
			assertEquals("P-1M2DT-3S", values.getArray().get(3).getString());

			// A cast restores the date, the timestamp and the interval
			final Value cast = surreal.query("RETURN [<date> $d, <timestamp> $ts, <interval> $i]", vars).take(0);
			assertEquals(LocalDate.of(1969, 7, 20), cast.getArray().get(0).getDate());
			assertEquals(LocalDateTime.of(1969, 7, 20, 20, 17, 40, 123_456_789), cast.getArray().get(1).getTimestamp());
			assertEquals(new Interval(-1, 2, -3_000_000L), cast.getArray().get(2).getInterval());
			// ...but not the time
			assertThrows(SurrealException.class, () -> surreal.query("RETURN <time> $t", vars).take(0));
			// Binding the text and casting it works
			final Value time = surreal.query("RETURN <time> $t",
					Collections.singletonMap("t", ValueMut.createString("20:17:40.123456789"))).take(0);
			assertEquals(LocalTime.of(20, 17, 40, 123_456_789), time.getTime());

			// Typed fields coerce a datetime into a date or a timestamp, but not a duration
			// into a time or a string into an interval
			surreal.query("DEFINE TABLE temporal_remote SCHEMAFULL; DEFINE FIELD date ON temporal_remote TYPE date;"
					+ " DEFINE FIELD timestamp ON temporal_remote TYPE timestamp;"
					+ " DEFINE FIELD time ON temporal_remote TYPE time;"
					+ " DEFINE FIELD interval ON temporal_remote TYPE interval;");
			final Value created = surreal
					.query("CREATE temporal_remote:1 CONTENT { date: $d, timestamp: $ts,"
							+ " time: <time> '20:17:40', interval: <interval> $i } RETURN date, timestamp", vars)
					.take(0);
			assertEquals("[{ date: pd'1969-07-20', timestamp: ts'1969-07-20T20:17:40.123456789' }]",
					created.toString());
			assertThrows(SurrealException.class,
					() -> surreal.query(
							"CREATE temporal_remote:2 CONTENT { date: $d, timestamp: $ts, time: $t, interval: $i }",
							vars).take(0));
			assertThrows(SurrealException.class,
					() -> surreal.query(
							"CREATE temporal_remote:3 CONTENT { date: $d, timestamp: $ts, time: <time> '01:02:03',"
									+ " interval: $i }",
							vars).take(0));
		}
	}

	/** Same shape as the temporal POJO, every field read as text. */
	public static class KindsHolder {
		public String date;
		public String time;
		public String timestamp;
		public String interval;
		public String period;
	}
}
