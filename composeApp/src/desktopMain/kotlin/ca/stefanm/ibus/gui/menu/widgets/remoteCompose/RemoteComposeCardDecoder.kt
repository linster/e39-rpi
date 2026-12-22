package ca.stefanm.ibus.gui.menu.widgets.remoteCompose

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.VariableSupport
import androidx.compose.remote.core.operations.BitmapData
import androidx.compose.remote.core.operations.FloatExpression
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.ShaderData
import androidx.compose.remote.core.operations.layout.ActionOperation
import androidx.compose.remote.core.operations.layout.ClickModifierOperation
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.ImageLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.BorderModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ClipRectModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HostNamedActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.RoundedClipRectModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.utilities.ArrayAccess
import androidx.compose.remote.core.operations.utilities.DataMap
import androidx.compose.remote.core.operations.utilities.ImageScaling
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * Live stateful RemoteCompose card session wrapping a decoded `CoreDocument` and its
 * [RemoteContext] (#203, #229).
 *
 * Supports:
 * - Embedded `BitmapData` + `ImageLayout`
 * - In-document `StateLayout` + `ComponentVisibilityOperation`
 * - Generic in-document click actions (`ValueIntegerChangeActionOperation`,
 *   `ValueIntegerExpressionChangeActionOperation`, `ValueStringChangeActionOperation`, etc.)
 *   that mutate state and re-extract the [RcSceneDocument] with zero domain-specific host code.
 */
class RemoteComposeCardSession internal constructor(
    private val doc: CoreDocument,
    private val ctx: HmiStateOnlyRemoteContext,
    val widthPx: Int,
    val heightPx: Int,
    val contentDescription: String?,
) {
    private var localActionGroups: List<List<ActionOperation>> = emptyList()

    fun extractScene(): RcSceneDocument {
        val collectedActions = mutableListOf<List<ActionOperation>>()
        val rootComponent = doc.rootLayoutComponent
        val rootNode = if (rootComponent != null) {
            RemoteComposeCardDecoder.convertComponent(rootComponent, ctx, doc, collectedActions)
        } else {
            RcSceneNode.Box()
        }
        localActionGroups = collectedActions
        return RcSceneDocument(
            widthPx = widthPx,
            heightPx = heightPx,
            contentDescription = contentDescription,
            root = rootNode,
        )
    }

    /** Executes all local RemoteCompose [ActionOperation]s registered at [actionIndex], refreshes dependent expressions, and re-extracts the scene. */
    fun invokeLocalAction(actionIndex: Int): RcSceneDocument {
        val ops = localActionGroups.getOrNull(actionIndex) ?: return extractScene()
        for (op in ops) {
            runCatching { op.runAction(ctx, doc) }
        }
        runCatching { doc.applyDataOperations(ctx) }
        return extractScene()
    }

    /** Current integer value for a named RemoteCompose variable (useful for unit tests/debugging). */
    fun getNamedInteger(name: String): Int? = ctx.getNamedInteger(name)
}

/**
 * Decodes a binary AndroidX RemoteCompose (`.rc`) wire document via `CoreDocument`
 * (`androidx.compose.remote:remote-core`) and extracts its component tree, embedded bitmaps,
 * modifiers, local state actions, and `HostAction` click targets into an [RcSceneDocument]
 * for native Compose Desktop HMI rendering (#203, #229).
 */
object RemoteComposeCardDecoder {

    fun open(rcBytes: ByteArray): RemoteComposeCardSession {
        val header = Header.readDirect(ByteArrayInputStream(rcBytes))
        val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rcBytes))
        val doc = CoreDocument()
        doc.initFromBuffer(buffer)

        val width = ((doc.getProperty(Header.DOC_WIDTH) as? Number)?.toInt()
            ?: (header.get(Header.DOC_WIDTH) as? Number)?.toInt()
            ?: doc.width).coerceAtLeast(1)
        val height = ((doc.getProperty(Header.DOC_HEIGHT) as? Number)?.toInt()
            ?: (header.get(Header.DOC_HEIGHT) as? Number)?.toInt()
            ?: doc.height).coerceAtLeast(1)
        val contentDesc = (doc.getProperty(Header.DOC_CONTENT_DESCRIPTION) as? String)
            ?: (header.get(Header.DOC_CONTENT_DESCRIPTION) as? String)
            ?: doc.contentDescription

        val stateCtx = HmiStateOnlyRemoteContext(width.toFloat(), height.toFloat())
        doc.initializeContext(stateCtx)

        return RemoteComposeCardSession(
            doc = doc,
            ctx = stateCtx,
            widthPx = width,
            heightPx = height,
            contentDescription = contentDesc,
        )
    }

    fun decode(rcBytes: ByteArray): RcSceneDocument = open(rcBytes).extractScene()

    internal fun convertComponent(
        component: Component,
        ctx: HmiStateOnlyRemoteContext,
        doc: CoreDocument,
        localActions: MutableList<List<ActionOperation>>,
    ): RcSceneNode {
        if (component is LayoutComponent && isHiddenByVisibilityModifier(component, ctx)) {
            return RcSceneNode.Spacer()
        }

        val modifiers = (component as? LayoutComponent)
            ?.let { extractModifiers(it, ctx, doc, localActions) }
            .orEmpty()

        return when (component) {
            is RootLayoutComponent -> {
                val kids = component.list.filterIsInstance<Component>()
                    .map { convertComponent(it, ctx, doc, localActions) }
                if (kids.size == 1 && modifiers.isEmpty()) {
                    kids.first()
                } else {
                    RcSceneNode.Box(modifiers = modifiers, children = kids)
                }
            }

            is StateLayout -> {
                val kids = component.childrenComponents
                if (kids.isEmpty()) {
                    RcSceneNode.Box(modifiers = modifiers)
                } else {
                    val rawIdx = ctx.getInteger(component.indexId)
                    val activeIdx = ((rawIdx % kids.size) + kids.size) % kids.size
                    val activeChild = convertComponent(kids[activeIdx], ctx, doc, localActions)
                    RcSceneNode.Box(
                        modifiers = modifiers,
                        horizontalAlign = RcHorizontalAlign.START,
                        verticalAlign = RcVerticalAlign.TOP,
                        children = listOf(activeChild),
                    )
                }
            }

            is ImageLayout -> {
                val decoded = ctx.getBitmap(component.bitmapId)
                if (decoded != null && decoded.encodedBytes.isNotEmpty()) {
                    RcSceneNode.Image(
                        modifiers = modifiers,
                        bitmapId = component.bitmapId,
                        imageBytes = decoded.encodedBytes,
                        widthPx = decoded.widthPx,
                        heightPx = decoded.heightPx,
                        contentScale = mapContentScale(component.scaleType),
                        alpha = component.alpha.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
                    )
                } else {
                    RcSceneNode.Spacer(modifiers = modifiers)
                }
            }

            is ColumnLayout -> RcSceneNode.Column(
                modifiers = modifiers,
                horizontalAlign = mapHorizontalAlign(component.horizontalPositioning),
                verticalArrangement = mapVerticalArrangement(component.verticalPositioning),
                spacedByDp = component.spacedByValue.takeIf { it.isFinite() && it > 0f } ?: 0f,
                children = component.childrenComponents.map { convertComponent(it, ctx, doc, localActions) },
            )

            is RowLayout -> RcSceneNode.Row(
                modifiers = modifiers,
                horizontalArrangement = mapHorizontalArrangement(component.horizontalPositioning),
                verticalAlign = mapVerticalAlign(component.verticalPositioning),
                spacedByDp = component.spacedByValue.takeIf { it.isFinite() && it > 0f } ?: 0f,
                children = component.childrenComponents.map { convertComponent(it, ctx, doc, localActions) },
            )

            is BoxLayout -> RcSceneNode.Box(
                modifiers = modifiers,
                horizontalAlign = mapHorizontalAlign(component.horizontalPositioning),
                verticalAlign = mapVerticalAlign(component.verticalPositioning),
                children = component.childrenComponents.map { convertComponent(it, ctx, doc, localActions) },
            )

            is CoreText -> {
                val textId = component.textId ?: -1
                val resolvedText = resolveText(textId, ctx, doc)
                val resolvedColor = if (component.isDynamicColorEnabled) {
                    ctx.getColor(component.colorId)
                } else {
                    component.colorValue
                }
                val fontSize = component.fontSizeValue.takeIf { it.isFinite() && it > 0f }
                    ?: component.fontSize.takeIf { it.isFinite() && it > 0f }
                    ?: 14f
                val fontWeight = component.fontWeightValue.takeIf { it.isFinite() && it > 0f }?.roundToInt() ?: 400
                RcSceneNode.Text(
                    modifiers = modifiers,
                    text = resolvedText,
                    colorArgb = resolvedColor,
                    fontSizeSp = fontSize,
                    fontWeight = fontWeight,
                    italic = component.fontStyle == 1,
                    textAlign = mapTextAlign(component.textAlignValue),
                    overflow = mapOverflow(component.overflow),
                    maxLines = component.maxLines.takeIf { it > 0 } ?: Int.MAX_VALUE,
                )
            }

            is TextLayout -> {
                val textId = component.textId ?: -1
                val resolvedText = resolveText(textId, ctx, doc)
                val resolvedColor = if (component.isDynamicColorEnabled) {
                    ctx.getColor(component.color)
                } else {
                    component.colorValue
                }
                val fontSize = component.fontSizeValue.takeIf { it.isFinite() && it > 0f }
                    ?: component.fontSize.takeIf { it.isFinite() && it > 0f }
                    ?: 14f
                val fontWeight = component.fontWeight.takeIf { it.isFinite() && it > 0f }?.roundToInt() ?: 400
                RcSceneNode.Text(
                    modifiers = modifiers,
                    text = resolvedText,
                    colorArgb = resolvedColor,
                    fontSizeSp = fontSize,
                    fontWeight = fontWeight,
                    italic = false,
                    textAlign = mapTextAlign(component.textAlignValue),
                    overflow = mapOverflow(component.overflow),
                    maxLines = component.maxLines.takeIf { it > 0 } ?: Int.MAX_VALUE,
                )
            }

            is LayoutComponent -> {
                val kids = component.childrenComponents
                if (kids.isEmpty()) {
                    RcSceneNode.Spacer(modifiers = modifiers)
                } else {
                    RcSceneNode.Box(
                        modifiers = modifiers,
                        children = kids.map { convertComponent(it, ctx, doc, localActions) },
                    )
                }
            }

            else -> RcSceneNode.Spacer(modifiers = modifiers)
        }
    }

    private fun isHiddenByVisibilityModifier(
        component: LayoutComponent,
        ctx: HmiStateOnlyRemoteContext,
    ): Boolean {
        val ops = component.componentModifiers.modifiersList.orEmpty()
        for (op in ops) {
            if (op is ComponentVisibilityOperation) {
                val vis = ctx.getInteger(op.visibilityId)
                if (vis != 0) return true
            }
        }
        return false
    }

    private fun Float.finiteOrZero(): Float = if (isFinite()) this else 0f

    private fun extractModifiers(
        component: LayoutComponent,
        ctx: HmiStateOnlyRemoteContext,
        doc: CoreDocument,
        localActions: MutableList<List<ActionOperation>>,
    ): List<RcSceneModifier> {
        val result = mutableListOf<RcSceneModifier>()
        val ops = component.componentModifiers.modifiersList.orEmpty()

        for (op in ops) {
            when (op) {
                is PaddingModifierOperation -> {
                    result += RcSceneModifier.Padding(
                        left = op.left.finiteOrZero(),
                        top = op.top.finiteOrZero(),
                        right = op.right.finiteOrZero(),
                        bottom = op.bottom.finiteOrZero(),
                    )
                }

                is RoundedClipRectModifierOperation -> {
                    result += RcSceneModifier.ClipRounded(
                        topStart = op.x1.finiteOrZero(),
                        topEnd = op.y1.finiteOrZero(),
                        bottomEnd = op.x2.finiteOrZero(),
                        bottomStart = op.y2.finiteOrZero(),
                    )
                }

                is ClipRectModifierOperation -> {
                    result += RcSceneModifier.ClipRect
                }

                is BackgroundModifierOperation -> {
                    val argb = if (op.useColorId) {
                        ctx.getColor(op.colorId)
                    } else {
                        rgbaFloatsToArgb(op.rId, op.gId, op.bId, op.aId)
                    }
                    result += RcSceneModifier.Background(argb)
                }

                is BorderModifierOperation -> {
                    val argb = if (op.useColorId) {
                        ctx.getColor(op.colorId)
                    } else {
                        rgbaFloatsToArgb(op.r, op.g, op.b, op.a)
                    }
                    result += RcSceneModifier.Border(
                        widthDp = op.borderWidth.finiteOrZero(),
                        cornerRadiusDp = op.roundedCorner.finiteOrZero(),
                        argb = argb,
                    )
                }

                is WidthModifierOperation -> {
                    result += RcSceneModifier.Width(
                        kind = mapDimensionKind(op.type),
                        value = op.value.finiteOrZero(),
                    )
                }

                is HeightModifierOperation -> {
                    result += RcSceneModifier.Height(
                        kind = mapDimensionKind(op.type),
                        value = op.value.finiteOrZero(),
                    )
                }

                is ClickModifierOperation -> {
                    val nonHostOps = mutableListOf<ActionOperation>()
                    for (action in op.mList.orEmpty()) {
                        if (action is HostNamedActionOperation) {
                            val name = resolveText(action.textId, ctx, doc)
                            val payload = when (action.type) {
                                HostNamedActionOperation.STRING_TYPE -> resolveText(action.valueId, ctx, doc)
                                HostNamedActionOperation.INT_TYPE -> ctx.getInteger(action.valueId).toString()
                                HostNamedActionOperation.FLOAT_TYPE -> ctx.getFloat(action.valueId).toString()
                                else -> null
                            }
                            if (name.isNotBlank()) {
                                result += RcSceneModifier.ClickHostAction(actionName = name, payload = payload)
                            }
                        } else if (action is ActionOperation) {
                            nonHostOps += action
                        }
                    }
                    if (nonHostOps.isNotEmpty()) {
                        val actionIdx = localActions.size
                        localActions += nonHostOps
                        result += RcSceneModifier.ClickLocalAction(actionIndex = actionIdx)
                    }
                }
            }
        }
        return result
    }

    private fun resolveText(id: Int, ctx: HmiStateOnlyRemoteContext, doc: CoreDocument): String =
        ctx.getText(id) ?: doc.getText(id) ?: ""

    private fun rgbaFloatsToArgb(r: Float, g: Float, b: Float, a: Float): Int {
        val ai = (a.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt() and 0xFF
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun mapDimensionKind(type: DimensionModifierOperation.Type): RcDimensionKind = when (type) {
        DimensionModifierOperation.Type.FILL,
        DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH,
        DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT,
        -> RcDimensionKind.FILL
        DimensionModifierOperation.Type.EXACT,
        DimensionModifierOperation.Type.EXACT_DP,
        -> RcDimensionKind.EXACT
        DimensionModifierOperation.Type.WEIGHT -> RcDimensionKind.WEIGHT
        else -> RcDimensionKind.WRAP
    }

    private fun mapContentScale(scaleType: Int): RcContentScaleKind = when (scaleType) {
        ImageScaling.SCALE_NONE -> RcContentScaleKind.NONE
        ImageScaling.SCALE_INSIDE -> RcContentScaleKind.INSIDE
        ImageScaling.SCALE_FILL_WIDTH -> RcContentScaleKind.FILL_WIDTH
        ImageScaling.SCALE_FILL_HEIGHT -> RcContentScaleKind.FILL_HEIGHT
        ImageScaling.SCALE_FIT -> RcContentScaleKind.FIT
        ImageScaling.SCALE_FILL_BOUNDS -> RcContentScaleKind.FILL_BOUNDS
        ImageScaling.SCALE_CROP -> RcContentScaleKind.CROP
        else -> RcContentScaleKind.FIT
    }

    private fun mapHorizontalAlign(pos: Int): RcHorizontalAlign = when (pos) {
        BoxLayout.CENTER -> RcHorizontalAlign.CENTER
        BoxLayout.END -> RcHorizontalAlign.END
        else -> RcHorizontalAlign.START
    }

    private fun mapVerticalAlign(pos: Int): RcVerticalAlign = when (pos) {
        BoxLayout.CENTER -> RcVerticalAlign.CENTER
        BoxLayout.BOTTOM -> RcVerticalAlign.BOTTOM
        else -> RcVerticalAlign.TOP
    }

    private fun mapHorizontalArrangement(pos: Int): RcArrangement = when (pos) {
        RowLayout.CENTER -> RcArrangement.CENTER
        RowLayout.END -> RcArrangement.END
        RowLayout.SPACE_BETWEEN -> RcArrangement.SPACE_BETWEEN
        RowLayout.SPACE_EVENLY -> RcArrangement.SPACE_EVENLY
        RowLayout.SPACE_AROUND -> RcArrangement.SPACE_AROUND
        else -> RcArrangement.START
    }

    private fun mapVerticalArrangement(pos: Int): RcArrangement = when (pos) {
        ColumnLayout.CENTER -> RcArrangement.CENTER
        ColumnLayout.BOTTOM -> RcArrangement.END
        ColumnLayout.SPACE_BETWEEN -> RcArrangement.SPACE_BETWEEN
        ColumnLayout.SPACE_EVENLY -> RcArrangement.SPACE_EVENLY
        ColumnLayout.SPACE_AROUND -> RcArrangement.SPACE_AROUND
        else -> RcArrangement.START
    }

    private fun mapTextAlign(align: Int): RcTextAlignKind = when (align) {
        CoreText.TEXT_ALIGN_CENTER -> RcTextAlignKind.CENTER
        CoreText.TEXT_ALIGN_RIGHT, CoreText.TEXT_ALIGN_END -> RcTextAlignKind.END
        CoreText.TEXT_ALIGN_JUSTIFY -> RcTextAlignKind.JUSTIFY
        else -> RcTextAlignKind.START
    }

    private fun mapOverflow(overflow: Int): RcTextOverflowKind = when (overflow) {
        CoreText.OVERFLOW_VISIBLE -> RcTextOverflowKind.VISIBLE
        CoreText.OVERFLOW_ELLIPSIS,
        CoreText.OVERFLOW_START_ELLIPSIS,
        CoreText.OVERFLOW_MIDDLE_ELLIPSIS,
        -> RcTextOverflowKind.ELLIPSIS
        else -> RcTextOverflowKind.CLIP
    }
}

internal data class DecodedRcBitmap(
    val widthPx: Int,
    val heightPx: Int,
    val encodedBytes: ByteArray,
)

internal class HmiStateOnlyRemoteContext(width: Float, height: Float) : RemoteContext() {
    private val variableNames = mutableMapOf<String, Int>()
    private val shaders = mutableMapOf<Int, ShaderData>()
    private val longValues = mutableMapOf<Int, Long>()
    private val bitmaps = mutableMapOf<Int, DecodedRcBitmap>()

    init {
        mDensity = 1f
        mWidth = width
        mHeight = height
        mViewportWidth = width
        mViewportHeight = height
        mRemoteComposeState.setContext(this)
        mRemoteComposeState.setWindowWidth(width)
        mRemoteComposeState.setWindowHeight(height)
    }

    fun getBitmap(imageId: Int): DecodedRcBitmap? = bitmaps[imageId]
    fun getNamedInteger(name: String): Int? = variableNames[name]?.let { getInteger(it) }

    override fun loadPathData(instanceId: Int, winding: Int, floatPath: FloatArray) {
        mRemoteComposeState.putPathData(instanceId, floatPath)
        mRemoteComposeState.putPathWinding(instanceId, winding)
    }
    override fun getPathData(instanceId: Int): FloatArray? = mRemoteComposeState.getPathData(instanceId)
    override fun loadVariableName(varName: String, varId: Int, varType: Int) { variableNames[varName] = varId }
    override fun loadColor(id: Int, color: Int) { mRemoteComposeState.updateColor(id, color) }
    override fun setNamedColorOverride(colorName: String, color: Int) { variableNames[colorName]?.let { mRemoteComposeState.overrideColor(it, color) } }
    override fun setNamedStringOverride(stringName: String, value: String) { variableNames[stringName]?.let { mRemoteComposeState.overrideData(it, value) } }
    override fun clearNamedStringOverride(stringName: String) { variableNames[stringName]?.let { mRemoteComposeState.clearDataOverride(it) } }
    override fun setNamedBooleanOverride(booleanName: String, value: Boolean) { variableNames[booleanName]?.let { mRemoteComposeState.overrideInteger(it, if (value) 1 else 0) } }
    override fun clearNamedBooleanOverride(booleanName: String) { variableNames[booleanName]?.let { mRemoteComposeState.clearIntegerOverride(it) } }
    override fun setNamedIntegerOverride(integerName: String, value: Int) { variableNames[integerName]?.let { mRemoteComposeState.overrideInteger(it, value) } }
    override fun clearNamedIntegerOverride(integerName: String) { variableNames[integerName]?.let { mRemoteComposeState.clearIntegerOverride(it) } }
    override fun setNamedFloatOverride(floatName: String, value: Float) { variableNames[floatName]?.let { mRemoteComposeState.overrideFloat(it, value) } }
    override fun clearNamedFloatOverride(floatName: String) { variableNames[floatName]?.let { mRemoteComposeState.clearFloatOverride(it) } }
    override fun setNamedLong(name: String, value: Long) { variableNames[name]?.let { longValues[it] = value } }
    override fun setNamedDataOverride(dataName: String, value: Any) { variableNames[dataName]?.let { mRemoteComposeState.overrideData(it, value) } }
    override fun clearNamedDataOverride(dataName: String) { variableNames[dataName]?.let { mRemoteComposeState.clearDataOverride(it) } }
    override fun addCollection(id: Int, collection: ArrayAccess) { mRemoteComposeState.addCollection(id, collection) }
    override fun putDataMap(id: Int, map: DataMap) { mRemoteComposeState.putDataMap(id, map) }
    override fun getDataMap(id: Int): DataMap? = mRemoteComposeState.getDataMap(id)
    override fun runAction(id: Int, metadata: String) {}
    override fun runNamedAction(id: Int, value: Any?) {}
    override fun putObject(id: Int, value: Any) { mRemoteComposeState.updateObject(id, value) }
    override fun getObject(id: Int): Any? = mRemoteComposeState.getObject(id)
    override fun hapticEffect(type: Int) {}

    override fun loadBitmap(
        imageId: Int,
        encoding: Short,
        type: Short,
        width: Int,
        height: Int,
        bitmap: ByteArray,
    ) {
        if (bitmaps.containsKey(imageId)) return
        if (bitmap.isEmpty()) return
        if (encoding != BitmapData.ENCODING_INLINE) return

        val encoded: ByteArray = when (type) {
            BitmapData.TYPE_PNG_8888, BitmapData.TYPE_PNG, BitmapData.TYPE_PNG_ALPHA_8 -> bitmap
            BitmapData.TYPE_RAW8888 -> {
                if (width <= 0 || height <= 0 || bitmap.size < width * height * 4) return
                encodeRawRgbaToPng(bitmap, width, height) ?: return
            }
            else -> bitmap
        }
        bitmaps[imageId] = DecodedRcBitmap(
            widthPx = width.coerceAtLeast(0),
            heightPx = height.coerceAtLeast(0),
            encodedBytes = encoded,
        )
    }

    override fun loadText(id: Int, text: String) { mRemoteComposeState.updateData(id, text) }
    override fun getText(id: Int): String? = mRemoteComposeState.getFromId(id) as? String
    override fun loadFloat(id: Int, value: Float) { mRemoteComposeState.updateFloat(id, value) }
    override fun overrideFloat(id: Int, value: Float) { mRemoteComposeState.overrideFloat(id, value) }
    override fun loadInteger(id: Int, value: Int) { mRemoteComposeState.updateInteger(id, value) }
    override fun overrideInteger(id: Int, value: Int) { mRemoteComposeState.overrideInteger(id, value) }
    override fun overrideText(id: Int, valueId: Int) { getText(valueId)?.let { mRemoteComposeState.overrideData(id, it) } }
    override fun loadAnimatedFloat(id: Int, animatedFloat: FloatExpression) { mRemoteComposeState.cacheData(id, animatedFloat) }
    override fun loadShader(id: Int, value: ShaderData) { shaders[id] = value }
    override fun getFloat(id: Int): Float = mRemoteComposeState.getFloat(id)
    override fun getInteger(id: Int): Int = mRemoteComposeState.getInteger(id)
    override fun getLong(id: Int): Long = longValues[id] ?: mRemoteComposeState.getInteger(id).toLong()
    override fun getColor(id: Int): Int = mRemoteComposeState.getColor(id)
    override fun listensTo(id: Int, variableSupport: VariableSupport) { mRemoteComposeState.listenToVar(id, variableSupport) }
    override fun updateOps(): Int = 0
    override fun getShader(id: Int): ShaderData? = shaders[id]
    override fun addClickArea(id: Int, contentDescriptionId: Int, left: Float, top: Float, right: Float, bottom: Float, metadataId: Int) {}

    private fun encodeRawRgbaToPng(rgba: ByteArray, width: Int, height: Int): ByteArray? = runCatching {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        var off = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val r = rgba[off].toInt() and 0xFF
                val g = rgba[off + 1].toInt() and 0xFF
                val b = rgba[off + 2].toInt() and 0xFF
                val a = rgba[off + 3].toInt() and 0xFF
                img.setRGB(x, y, (a shl 24) or (r shl 16) or (g shl 8) or b)
                off += 4
            }
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        out.toByteArray()
    }.getOrNull()
}
