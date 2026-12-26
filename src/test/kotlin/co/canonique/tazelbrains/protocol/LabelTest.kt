// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelTest {
    @Test
    fun parsesCanonicalLabels() {
        assertEquals(Label(null, "", "hello"), Label.parse("//:hello"))
        assertEquals(Label(null, "a/b", "c"), Label.parse(" //a/b:c "))
        assertEquals(Label(null, "a/b", "b"), Label.parse("//a/b"))
        assertEquals(Label("repo", "a", "b"), Label.parse("@repo//a:b"))
    }

    @Test
    fun writesThemBack() {
        listOf("//:hello", "//a/b:c", "@repo//a:b").forEach { assertEquals(it, Label.parse(it).toString()) }
        assertEquals("//a", Label.parse("//a:x")!!.packageLabel)
        assertEquals("@r//", Label.parse("@r//:x")!!.packageLabel)
    }

    @Test
    fun refusesWhatIsNotALabel() {
        listOf(
            "", "hello", ":hello", "//...", "//a/...", "@repo", "@bad repo//a:b", "//a/:b", "//a:", "//", "//a b:c",
            "//a:b c", "//a:b:c", "-//a:b",
        ).forEach { assertNull(it, Label.parse(it)) }
    }

    @Test
    fun namesThePackageOfADirectory() {
        assertEquals("", Label.packageOf(""))
        assertEquals("a/b", Label.packageOf("/a/b/"))
        assertEquals("a/b", Label.packageOf("a\\b"))
        assertNull(Label.packageOf("a/../b"))
        assertNull(Label.packageOf("a b"))
    }

    @Test
    fun refusesArgumentsThatWouldBeOptions() {
        assertTrue(Label.isSafeTargetArgument("//..."))
        assertFalse(Label.isSafeTargetArgument("--nocache"))
        assertFalse(Label.isSafeTargetArgument("  -x"))
        assertFalse(Label.isSafeTargetArgument(" "))
    }
}
