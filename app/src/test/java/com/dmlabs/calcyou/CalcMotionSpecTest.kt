package com.dmlabs.calcyou

import org.junit.Assert.*
import org.junit.Test

class CalcMotionSpecTest {
    @Test fun pressAndReleaseHaveDistinctTactileGeometry() {
        val rest = CalcMotionSpec.keyPose(0f, false)
        val down = CalcMotionSpec.keyPose(1f, false)
        val bounce = CalcMotionSpec.keyPose(-.20f, false)
        assertEquals(1f,rest.scale,0f)
        assertTrue(down.scale < .90f)
        assertEquals(25,down.roundPercent)
        assertTrue(down.tone>0f)
        assertTrue(bounce.scale>1f)
        assertTrue(bounce.scale<=1.031f)
        assertEquals(50,bounce.roundPercent)
        assertEquals(0f,bounce.tone,0f)
        assertTrue(CalcMotionSpec.RELEASE_DAMPING<CalcMotionSpec.PRESS_DAMPING)
        assertTrue(CalcMotionSpec.PRESS_STIFFNESS>CalcMotionSpec.RELEASE_STIFFNESS)
    }

    @Test fun reducedMotionPreservesStateFeedbackWithoutSpatialMotion() {
        assertTrue(CalcMotionSpec.reduced(0f))
        assertTrue(CalcMotionSpec.reduced(Float.NaN))
        assertFalse(CalcMotionSpec.reduced(.5f))
        assertFalse(CalcMotionSpec.reduced(2f))
        val down=CalcMotionSpec.keyPose(1f,true,true)
        assertEquals(1f,down.scale,0f)
        assertEquals(50,down.roundPercent)
        assertEquals(16f,down.compactRadiusDp,0f)
        assertTrue(down.tone>0f)
    }

    @Test fun interruptedOrExtremeSpringValuesStayWithinSafeBounds() {
        for (compact in listOf(false,true)) {
            for (raw in listOf(-20f,-1f,0f,.1f,.42f,1f,20f,Float.NaN,Float.POSITIVE_INFINITY)) {
                val p=CalcMotionSpec.keyPose(raw,compact)
                assertTrue(p.scale in .865f..1.031f)
                assertTrue(p.roundPercent in 25..50)
                assertTrue(p.compactRadiusDp in 8f..16f)
                assertTrue(p.tone in 0f..0.11f)
            }
        }
    }
}
