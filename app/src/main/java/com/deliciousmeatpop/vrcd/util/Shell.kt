package com.deliciousmeatpop.vrcd.util

/**
 * Single-quoted shell argument; keeps odd characters out of `sh -c`.
 * `'` is escaped as `'\''`, which is valid inside single quotes.
 */
fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
