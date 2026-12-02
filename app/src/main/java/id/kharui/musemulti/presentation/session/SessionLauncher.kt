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
            10 -> Slot10Activity::class.java
            11 -> Slot11Activity::class.java
            12 -> Slot12Activity::class.java
            13 -> Slot13Activity::class.java
            14 -> Slot14Activity::class.java
            15 -> Slot15Activity::class.java
            16 -> Slot16Activity::class.java
            17 -> Slot17Activity::class.java
            18 -> Slot18Activity::class.java
            19 -> Slot19Activity::class.java
            20 -> Slot20Activity::class.java
            21 -> Slot21Activity::class.java
            22 -> Slot22Activity::class.java
            23 -> Slot23Activity::class.java
            24 -> Slot24Activity::class.java
            25 -> Slot25Activity::class.java
            26 -> Slot26Activity::class.java
            27 -> Slot27Activity::class.java
            28 -> Slot28Activity::class.java
            29 -> Slot29Activity::class.java
            30 -> Slot30Activity::class.java
            31 -> Slot31Activity::class.java
            32 -> Slot32Activity::class.java
            33 -> Slot33Activity::class.java
            34 -> Slot34Activity::class.java
            35 -> Slot35Activity::class.java
            36 -> Slot36Activity::class.java
            37 -> Slot37Activity::class.java
            38 -> Slot38Activity::class.java
            39 -> Slot39Activity::class.java
            40 -> Slot40Activity::class.java
            41 -> Slot41Activity::class.java
            42 -> Slot42Activity::class.java
            43 -> Slot43Activity::class.java
            44 -> Slot44Activity::class.java
            45 -> Slot45Activity::class.java
            46 -> Slot46Activity::class.java
            47 -> Slot47Activity::class.java
            48 -> Slot48Activity::class.java
            49 -> Slot49Activity::class.java
            50 -> Slot50Activity::class.java
            else -> error("Slot di luar jangkauan: $slot")
        }
        return Intent(context, target)
    }
}
