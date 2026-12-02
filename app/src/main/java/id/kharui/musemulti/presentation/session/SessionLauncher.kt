package id.kharui.musemulti.presentation.session

import android.content.Context
import android.content.Intent
import id.kharui.musemulti.domain.model.SlotConstraints

/**
 * Pemetaan slot → Activity sesi, dipakai layar manager untuk meluncurkan sesi
 * sebagai Intent (navigasi lintas-proses memang harus berupa Intent Activity;
 * lihat catatan arsitektur di KharuiNavHost).
 */
object SessionLauncher {

    fun intent(context: Context, slot: Int): Intent {
        require(SlotConstraints.isValid(slot)) { "Slot tidak valid: $slot" }
        val target = when (slot) {
            1 -> Slot1Activity::class.java
            2 -> Slot2Activity::class.java
            3 -> Slot3Activity::class.java
            4 -> Slot4Activity::class.java
            5 -> Slot5Activity::class.java
            6 -> Slot6Activity::class.java
            7 -> Slot7Activity::class.java
            8 -> Slot8Activity::class.java
            9 -> Slot9Activity::class.java
            else -> Slot10Activity::class.java
        }
        return Intent(context, target)
    }
}
