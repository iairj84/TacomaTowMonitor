package com.tacomatow.monitor.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `higher patch is newer`() {
        assertTrue(UpdateChecker.isNewer("0.9.36", "0.9.35"))
    }

    @Test
    fun `same version is not newer`() {
        assertFalse(UpdateChecker.isNewer("0.9.36", "0.9.36"))
    }

    @Test
    fun `release tag prefix is ignored`() {
        assertTrue(UpdateChecker.isNewer("v0.9.36", "0.9.35"))
    }

    @Test
    fun `shorter version is not treated as newer`() {
        assertFalse(UpdateChecker.isNewer("1.0", "1.0.1"))
        assertTrue(UpdateChecker.isNewer("1.0.1", "1.0"))
    }
}
