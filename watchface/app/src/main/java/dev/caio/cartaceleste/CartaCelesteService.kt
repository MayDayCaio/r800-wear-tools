package dev.caio.cartaceleste

import android.graphics.RectF
import android.graphics.Typeface
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasComplicationFactory
import androidx.wear.watchface.ComplicationSlot
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.complications.ComplicationSlotBounds
import androidx.wear.watchface.complications.DefaultComplicationDataSourcePolicy
import androidx.wear.watchface.complications.SystemDataSources
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.style.CurrentUserStyleRepository

class CartaCelesteService : WatchFaceService() {

    private val fonts by lazy {
        fun load(file: String, wght: Int) =
            Typeface.Builder(assets, "fonts/$file").setFontVariationSettings("'wght' $wght").build()
        Fonts(serif = load("cormorant.ttf", 500), serifItalic = load("cormorant-italic.ttf", 500), mono = load("mono.ttf", 500))
    }

    /** Design-space (360 × 360) rectangle to the 0..1 bounds the library expects. */
    private fun unit(l: Float, t: Float, r: Float, b: Float) = ComplicationSlotBounds(RectF(l / 360f, t / 360f, r / 360f, b / 360f))

    private fun slot(id: Int, factory: CanvasComplicationFactory, types: List<ComplicationType>, policy: DefaultComplicationDataSourcePolicy, bounds: ComplicationSlotBounds) =
        ComplicationSlot.createRoundRectComplicationSlotBuilder(id, factory, types, policy, bounds).build()

    override fun createComplicationSlotsManager(currentUserStyleRepository: CurrentUserStyleRepository): ComplicationSlotsManager {
        val res = resources
        val gaugeTypes = listOf(ComplicationType.RANGED_VALUE, ComplicationType.SHORT_TEXT)
        return ComplicationSlotsManager(
            listOf(
                slot(NEXT_EVENT, nextEventFactory(res, fonts), listOf(ComplicationType.LONG_TEXT, ComplicationType.SHORT_TEXT),
                    DefaultComplicationDataSourcePolicy(SystemDataSources.DATA_SOURCE_NEXT_EVENT, ComplicationType.LONG_TEXT),
                    unit(84f, 226f, 276f, 258f)),
                slot(BATTERY, gaugeFactory(res, fonts, GaugeKind.BATTERY), gaugeTypes,
                    DefaultComplicationDataSourcePolicy(SystemDataSources.DATA_SOURCE_WATCH_BATTERY, ComplicationType.RANGED_VALUE),
                    unit(90f, 264f, 146f, 320f)),
                slot(STEPS, gaugeFactory(res, fonts, GaugeKind.STEPS), gaugeTypes,
                    DefaultComplicationDataSourcePolicy(SystemDataSources.DATA_SOURCE_STEP_COUNT, ComplicationType.SHORT_TEXT),
                    unit(152f, 264f, 208f, 320f)),
                slot(HEART, gaugeFactory(res, fonts, GaugeKind.HEART), gaugeTypes,
                    DefaultComplicationDataSourcePolicy(),
                    unit(214f, 264f, 270f, 320f)),
            ),
            currentUserStyleRepository,
        )
    }

    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository,
    ): WatchFace {
        val renderer = CartaRenderer(fonts, surfaceHolder, watchState, complicationSlotsManager, currentUserStyleRepository)
        return WatchFace(WatchFaceType.DIGITAL, renderer)
    }

    companion object {
        const val NEXT_EVENT = 0
        const val BATTERY = 1
        const val STEPS = 2
        const val HEART = 3
    }
}
