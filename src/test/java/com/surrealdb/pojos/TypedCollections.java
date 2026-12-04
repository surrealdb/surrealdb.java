package com.surrealdb.pojos;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class TypedCollections {

	public List<BigInteger> integers;
	public Set<LocalDate> dates;
	public List<LocalTime> times;
	public List<BigDecimal> decimals;
	public Map<String, BigDecimal> decimalMap;
	public Map<String, LocalDate> dateMap;
	public List<List<BigInteger>> nested;
	public Optional<BigInteger> optional;
	public byte[] bytes;
	public List<Short> shorts;
	public List<java.lang.Object> untyped;

}
