package id.kharui.musemulti.presentation.session

/**
 * Sepuluh activity sesi konkret — satu per slot.
 *
 * Kotlin mengizinkan banyak kelas top-level dalam satu file (di Java dulu
 * perlu 10 file terpisah). Setiap kelas HANYA menentukan nomor slot-nya;
 * seluruh perilaku ada di [AccountSessionActivity]. Pasangan prosesnya
 * dideklarasikan di AndroidManifest: SlotNActivity → android:process=":slotN",
 * launchMode singleTask.
 */
class Slot1Activity : AccountSessionActivity() {
    override val slot: Int = 1
}

class Slot2Activity : AccountSessionActivity() {
    override val slot: Int = 2
}

class Slot3Activity : AccountSessionActivity() {
    override val slot: Int = 3
}

class Slot4Activity : AccountSessionActivity() {
    override val slot: Int = 4
}

class Slot5Activity : AccountSessionActivity() {
    override val slot: Int = 5
}

class Slot6Activity : AccountSessionActivity() {
    override val slot: Int = 6
}

class Slot7Activity : AccountSessionActivity() {
    override val slot: Int = 7
}

class Slot8Activity : AccountSessionActivity() {
    override val slot: Int = 8
}

class Slot9Activity : AccountSessionActivity() {
    override val slot: Int = 9
}

class Slot10Activity : AccountSessionActivity() {
    override val slot: Int = 10
}
