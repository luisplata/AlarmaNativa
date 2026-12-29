package com.bellseboss.alarma.alarm

import android.app.AlarmManager
import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootReceiverTest {

    @Test
    fun `boot completed and exact alarm permission change are reconciliation actions`() {
        assertTrue(isReconciliationAction(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(
            isReconciliationAction(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED),
        )
        assertFalse(isReconciliationAction(null))
        assertFalse(isReconciliationAction(AndroidAlarmScheduler.ACTION_FIRE))
        assertFalse(isReconciliationAction(Intent.ACTION_MY_PACKAGE_REPLACED))
    }

    @Test
    fun `boot completed always reconciles, with or without exact alarm access`() {
        assertTrue(shouldReconcileBootAction(Intent.ACTION_BOOT_COMPLETED, canScheduleExact = true))
        assertTrue(shouldReconcileBootAction(Intent.ACTION_BOOT_COMPLETED, canScheduleExact = false))
    }

    @Test
    fun `exact alarm permission change reconciles only when the permission is granted`() {
        val action = AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        assertTrue(shouldReconcileBootAction(action, canScheduleExact = true))
        assertFalse(shouldReconcileBootAction(action, canScheduleExact = false))
    }

    @Test
    fun `other actions never reconcile`() {
        assertFalse(shouldReconcileBootAction(null, canScheduleExact = true))
        assertFalse(shouldReconcileBootAction(AndroidAlarmScheduler.ACTION_FIRE, canScheduleExact = true))
        assertFalse(shouldReconcileBootAction(Intent.ACTION_MY_PACKAGE_REPLACED, canScheduleExact = true))
    }
}
