package com.hopper.server;

//one search result: the vector's id, its distance to the query, and its text (null if none)
public record Hit(int id, float distance, String text) {}
