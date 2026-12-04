package com.surrealdb.pojos;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;

public class InstantTargets {

	public Instant instant;
	public ZonedDateTime zoned;
	public OffsetDateTime offset;
	public java.util.Date date;
	public java.sql.Timestamp sqlTimestamp;
	public Duration duration;

}
