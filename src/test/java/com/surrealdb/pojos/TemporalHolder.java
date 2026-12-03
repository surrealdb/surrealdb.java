package com.surrealdb.pojos;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;

import com.surrealdb.Interval;

public class TemporalHolder {

	public LocalDate date;
	public LocalTime time;
	public LocalDateTime timestamp;
	public Interval interval;
	public Period period;

}
