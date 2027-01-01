package com.multisensemagic.app

import android.content.Context
import com.multisensemagic.core.calibration.BiasVec3Calibration
import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.calibration.ScaleOffsetCalibration
import com.multisensemagic.core.calibration.TwoPointSpringCalibration

/**
 * SharedPreferences implementation of core CalibrationStore so learned per-device
 * calibration profiles persist across app launches.
 */
class CalibrationPrefsStore(context: Context) : CalibrationStore {
    private val prefs = context.getSharedPreferences("multisense_calibration", Context.MODE_PRIVATE)

    override fun saveScaleOffset(key: String, calibration: ScaleOffsetCalibration) {
        prefs.edit()
            .putString(
                "so_$key",
                "${calibration.scale}|${calibration.offset}|${calibration.sampleCount}|${calibration.residualRmse}"
            )
            .apply()
    }

    override fun loadScaleOffset(key: String): ScaleOffsetCalibration? {
        val raw = prefs.getString("so_$key", null) ?: return null
        val p = raw.split("|")
        if (p.size != 4) return null
        return try {
            ScaleOffsetCalibration(p[0].toDouble(), p[1].toDouble(), p[2].toInt(), p[3].toDouble())
        } catch (_: Throwable) {
            null
        }
    }

    override fun saveBiasVec3(key: String, bias: BiasVec3Calibration) {
        prefs.edit()
            .putString("v3_$key", "${bias.biasX}|${bias.biasY}|${bias.biasZ}|${bias.sampleCount}")
            .apply()
    }

    override fun loadBiasVec3(key: String): BiasVec3Calibration? {
        val raw = prefs.getString("v3_$key", null) ?: return null
        val p = raw.split("|")
        if (p.size != 4) return null
        return try {
            BiasVec3Calibration(p[0].toDouble(), p[1].toDouble(), p[2].toDouble(), p[3].toInt())
        } catch (_: Throwable) {
            null
        }
    }

    override fun saveSpringCalibration(key: String, calibration: TwoPointSpringCalibration) {
        prefs.edit()
            .putString(
                "sp_$key",
                "${calibration.baselineHz}|${calibration.referenceMassGrams}|${calibration.referenceHz}"
            )
            .apply()
    }

    override fun loadSpringCalibration(key: String): TwoPointSpringCalibration? {
        val raw = prefs.getString("sp_$key", null) ?: return null
        val p = raw.split("|")
        if (p.size != 3) return null
        return try {
            TwoPointSpringCalibration(p[0].toDouble(), p[1].toDouble(), p[2].toDouble())
        } catch (_: Throwable) {
            null
        }
    }

    override fun clear(key: String) {
        prefs.edit()
            .remove("so_$key")
            .remove("v3_$key")
            .remove("sp_$key")
            .apply()
    }
}
