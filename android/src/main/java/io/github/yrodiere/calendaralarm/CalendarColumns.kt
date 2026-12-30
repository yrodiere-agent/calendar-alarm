package io.github.yrodiere.calendaralarm

import android.database.Cursor

internal fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
internal fun Cursor.int(column: String) = getInt(getColumnIndexOrThrow(column))
internal fun Cursor.text(column: String) = getString(getColumnIndexOrThrow(column))
internal fun Cursor.missing(column: String) = isNull(getColumnIndexOrThrow(column))
