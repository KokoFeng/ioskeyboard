package com.feng.ioskeyboard

import android.app.Activity
import android.os.Bundle

/** Pilihan bahasa aplikasi ala Pengaturan iOS (English / Indonesia). */
class LanguageActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        if (Guard.blockIfTampered(this)) return
        build()
    }

    private fun build() {
        val ui = Screen(this, palette())
        ui.backButton(Lang.tr("Bahasa"))
        ui.title(Lang.tr("Bahasa"))
        ui.section(Lang.tr("Pilih bahasa"))
        ui.card(*Array(Lang.CODES.size) { i ->
            ui.checkRow(Lang.NAMES[i], Lang.NAMES[i], Lang.CODES[i] == Lang.code) { pick(i) }
        })
        ui.footer(Lang.tr("Bahasa berlaku untuk aplikasi dan tampilan keyboard."))
        ui.show()
    }

    private fun pick(i: Int) {
        if (Lang.CODES[i] == Lang.code) return
        Lang.set(this, i)
        build()
        window.decorView.alpha = 0.35f
        window.decorView.animate().alpha(1f).setDuration(260).start()
    }
}
