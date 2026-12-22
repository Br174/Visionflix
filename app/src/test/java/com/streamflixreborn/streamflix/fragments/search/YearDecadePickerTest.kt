package com.streamflixreborn.streamflix.fragments.search
import org.junit.Assert.*
import org.junit.Test
class YearDecadePickerTest {
  @Test fun allYearsOnce() {
    val decades = YearDecadePicker.groups(2026)
    assertEquals(15,decades.size)
    assertEquals((2026 downTo 1888).toList(),decades.flatten())
    assertTrue(decades.all { it.size <= 10 })
  }
}
