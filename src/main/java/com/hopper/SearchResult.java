package com.hopper;

//one search hit: which vector, and how far away it is from the query
public record SearchResult(int id, float distance) {
}
