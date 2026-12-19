package com.saara.assistant

import org.junit.Assert.*
import org.junit.Test

class SkillRegistryCacheTest {
  @Test
  fun ttlExpiresEntries() {
    SkillRegistry.CacheForTest.clear()
    SkillRegistry.CacheForTest.put("k1", "hello", now = 1000L, ttlMs = 100L)
    assertEquals("hello", SkillRegistry.CacheForTest.get("k1", now = 1050L))
    assertNull(SkillRegistry.CacheForTest.get("k1", now = 1201L))
    SkillRegistry.CacheForTest.clear()
  }

  @Test
  fun lruEvictsOldestWhenOverItemCap() {
    SkillRegistry.CacheForTest.clear()
    val max = SkillRegistry.CacheForTest.maxItems()
    for (i in 1..(max + 2)) {
      SkillRegistry.CacheForTest.put("k$i", "v$i", now = 1000L + i, ttlMs = 60_000L)
    }
    assertTrue(SkillRegistry.CacheForTest.size() <= max)
    // oldest should be evicted
    assertNull(SkillRegistry.CacheForTest.get("k1", now = 2000L))
    // newest should remain
    assertEquals("v${max + 2}", SkillRegistry.CacheForTest.get("k${max + 2}", now = 2000L))
    SkillRegistry.CacheForTest.clear()
  }
}
