package com.surrealdb.pojos;

import java.math.BigInteger;
import java.time.temporal.Temporal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;

public class ElementTypes {

	public enum Color {
		RED, GREEN
	}

	public Optional<List<BigInteger>> optionalBigIntegers;
	public Optional<List<Integer>> optionalInts;
	public Optional<Set<Integer>> optionalIntSet;
	public List<Integer> ints;
	public List<Long> longs;
	public Map<String, Integer> intMap;
	public List<String> strings;
	public SortedSet<Long> sorted;
	public List<Color> colors;
	public List<Optional<Long>> optionalElements;
	public Map<String, Optional<Long>> optionalMap;
	public List<Number> numbers;
	public List<Comparable<?>> comparables;
	public List<java.io.Serializable> serializables;
	public List<CharSequence> charSequences;
	public List<Temporal> temporals;

}
