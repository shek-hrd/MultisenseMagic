package com.multisensemagic.core.calibration

/**
 * Storage contract keeping calibration persistence decoupled from Android SharedPreferences.
 */
interface CalibrationStore {
    fun saveScaleOffset(key: String, calibration: ScaleOffsetCalibration)
    fun loadScaleOffset(key: String): ScaleOffsetCalibration?

    fun saveBiasVec3(key: String, bias: BiasVec3Calibration)
    fun loadBiasVec3(key: String): BiasVec3Calibration?

    fun saveSpringCalibration(key: String, calibration: TwoPointSpringCalibration)
    fun loadSpringCalibration(key: String): TwoPointSpringCalibration?

    fun clear(key: String)
}

class InMemoryCalibrationStore : CalibrationStore {
    private val scaleOffsets = HashMap<String, ScaleOffsetCalibration>()
    private val vec3Biases = HashMap<String, BiasVec3Calibration>()
    private val springs = HashMap<String, TwoPointSpringCalibration>()

    override fun saveScaleOffset(key: String, calibration: ScaleOffsetCalibration) {
        scaleOffsets[key] = calibration
    }

    override fun loadScaleOffset(key: String): ScaleOffsetCalibration? = scaleOffsets[key]

    override fun saveBiasVec3(key: String, bias: BiasVec3Calibration) {
        vec3Biases[key] = bias
    }

    override fun loadBiasVec3(key: String): BiasVec3Calibration? = vec3Biases[key]

    override fun saveSpringCalibration(key: String, calibration: TwoPointSpringCalibration) {
        springs[key] = calibration
    }

    override fun loadSpringCalibration(key: String): TwoPointSpringCalibration? = springs[key]

    override fun clear(key: String) {
        scaleOffsets.remove(key)
        vec3Biases.remove(key)
        springs.remove(key)
    }
}
