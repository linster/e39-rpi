package ca.stefanm.ibus.gui.menu.widgets.remoteCompose

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Platform-independent, Compose-renderable scene tree extracted from a decoded binary
 * AndroidX RemoteCompose (`.rc`) `CoreDocument` or pre-extracted `RcSceneDocument` JSON (#203).
 */
data class RcSceneDocument(
    val widthPx: Int,
    val heightPx: Int,
    val contentDescription: String? = null,
    val root: RcSceneNode,
)

enum class RcDimensionKind {
    WRAP,
    FILL,
    EXACT,
    WEIGHT,
}

enum class RcHorizontalAlign {
    START,
    CENTER,
    END,
}

enum class RcVerticalAlign {
    TOP,
    CENTER,
    BOTTOM,
}

enum class RcArrangement {
    START,
    CENTER,
    END,
    SPACE_BETWEEN,
    SPACE_EVENLY,
    SPACE_AROUND,
}

enum class RcTextAlignKind {
    START,
    CENTER,
    END,
    JUSTIFY,
}

enum class RcTextOverflowKind {
    CLIP,
    VISIBLE,
    ELLIPSIS,
}

enum class RcContentScaleKind {
    FIT,
    CROP,
    FILL_BOUNDS,
    INSIDE,
    NONE,
    FILL_WIDTH,
    FILL_HEIGHT,
}

sealed interface RcSceneModifier {
    data class Padding(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) : RcSceneModifier

    data class Background(
        val argb: Int,
    ) : RcSceneModifier

    data class Border(
        val widthDp: Float,
        val cornerRadiusDp: Float,
        val argb: Int,
    ) : RcSceneModifier

    data class ClipRounded(
        val topStart: Float,
        val topEnd: Float,
        val bottomEnd: Float,
        val bottomStart: Float,
    ) : RcSceneModifier

    object ClipRect : RcSceneModifier

    data class Width(
        val kind: RcDimensionKind,
        val value: Float = 0f,
    ) : RcSceneModifier

    data class Height(
        val kind: RcDimensionKind,
        val value: Float = 0f,
    ) : RcSceneModifier

    data class ClickHostAction(
        val actionName: String,
        val payload: String? = null,
    ) : RcSceneModifier

    /**
     * In-document RemoteCompose click action group (e.g. `ValueIntegerExpressionChangeActionOperation`
     * / `ValueIntegerChangeActionOperation` driving a `StateLayout` carousel) executed directly
     * inside [RemoteComposeCardSession] without leaving the card (#229).
     */
    data class ClickLocalAction(
        val actionIndex: Int,
    ) : RcSceneModifier
}

sealed interface RcSceneNode {
    val modifiers: List<RcSceneModifier>

    data class Box(
        override val modifiers: List<RcSceneModifier> = emptyList(),
        val horizontalAlign: RcHorizontalAlign = RcHorizontalAlign.START,
        val verticalAlign: RcVerticalAlign = RcVerticalAlign.TOP,
        val children: List<RcSceneNode> = emptyList(),
    ) : RcSceneNode

    data class Column(
        override val modifiers: List<RcSceneModifier> = emptyList(),
        val horizontalAlign: RcHorizontalAlign = RcHorizontalAlign.START,
        val verticalArrangement: RcArrangement = RcArrangement.START,
        val spacedByDp: Float = 0f,
        val children: List<RcSceneNode> = emptyList(),
    ) : RcSceneNode

    data class Row(
        override val modifiers: List<RcSceneModifier> = emptyList(),
        val horizontalArrangement: RcArrangement = RcArrangement.START,
        val verticalAlign: RcVerticalAlign = RcVerticalAlign.TOP,
        val spacedByDp: Float = 0f,
        val children: List<RcSceneNode> = emptyList(),
    ) : RcSceneNode

    data class Text(
        override val modifiers: List<RcSceneModifier> = emptyList(),
        val text: String,
        val colorArgb: Int,
        val fontSizeSp: Float,
        val fontWeight: Int = 400,
        val italic: Boolean = false,
        val textAlign: RcTextAlignKind = RcTextAlignKind.START,
        val overflow: RcTextOverflowKind = RcTextOverflowKind.CLIP,
        val maxLines: Int = Int.MAX_VALUE,
    ) : RcSceneNode

    data class Image(
        override val modifiers: List<RcSceneModifier> = emptyList(),
        val bitmapId: Int,
        val imageBytes: ByteArray,
        val widthPx: Int = 0,
        val heightPx: Int = 0,
        val contentScale: RcContentScaleKind = RcContentScaleKind.CROP,
        val alpha: Float = 1f,
        val contentDescription: String? = null,
    ) : RcSceneNode {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Image) return false
            return modifiers == other.modifiers &&
                bitmapId == other.bitmapId &&
                imageBytes.contentEquals(other.imageBytes) &&
                widthPx == other.widthPx &&
                heightPx == other.heightPx &&
                contentScale == other.contentScale &&
                alpha == other.alpha &&
                contentDescription == other.contentDescription
        }

        override fun hashCode(): Int {
            var result = modifiers.hashCode()
            result = 31 * result + bitmapId
            result = 31 * result + imageBytes.contentHashCode()
            result = 31 * result + widthPx
            result = 31 * result + heightPx
            result = 31 * result + contentScale.hashCode()
            result = 31 * result + alpha.hashCode()
            result = 31 * result + (contentDescription?.hashCode() ?: 0)
            return result
        }
    }

    data class Spacer(
        override val modifiers: List<RcSceneModifier> = emptyList(),
    ) : RcSceneNode
}

/**
 * Pure JSON parser for `nix-dripfeed`'s pre-extracted `RcSceneDocument` JSON format
 * (companion to [RemoteComposeCardDecoder] for direct binary `.rc` decoding).
 */
object RcSceneJsonParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(jsonText: String): RcSceneDocument =
        parse(json.parseToJsonElement(jsonText).jsonObject)

    fun parse(obj: JsonObject): RcSceneDocument {
        val width = (obj["widthPx"]?.jsonPrimitive?.intOrNull ?: 400).coerceAtLeast(1)
        val height = (obj["heightPx"]?.jsonPrimitive?.intOrNull ?: 234).coerceAtLeast(1)
        val desc = obj["contentDescription"]?.jsonPrimitive?.contentOrNull
        val root = (obj["root"] as? JsonObject)?.let(::parseNode) ?: RcSceneNode.Box()
        return RcSceneDocument(
            widthPx = width,
            heightPx = height,
            contentDescription = desc,
            root = root,
        )
    }

    private fun parseNode(obj: JsonObject): RcSceneNode {
        val type = obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "box"
        val modifiers = obj["modifiers"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.let(::parseModifier) }.orEmpty()
        val children = obj["children"]?.jsonArray?.mapNotNull { (it as? JsonObject)?.let(::parseNode) }.orEmpty()

        return when (type) {
            "column" -> RcSceneNode.Column(
                modifiers = modifiers,
                horizontalAlign = enumOrDefault(obj["horizontalAlign"]?.jsonPrimitive?.contentOrNull, RcHorizontalAlign.START),
                verticalArrangement = enumOrDefault(obj["verticalArrangement"]?.jsonPrimitive?.contentOrNull, RcArrangement.START),
                spacedByDp = obj["spacedByDp"]?.jsonPrimitive?.floatOrNull ?: 0f,
                children = children,
            )

            "row" -> RcSceneNode.Row(
                modifiers = modifiers,
                horizontalArrangement = enumOrDefault(obj["horizontalArrangement"]?.jsonPrimitive?.contentOrNull, RcArrangement.START),
                verticalAlign = enumOrDefault(obj["verticalAlign"]?.jsonPrimitive?.contentOrNull, RcVerticalAlign.TOP),
                spacedByDp = obj["spacedByDp"]?.jsonPrimitive?.floatOrNull ?: 0f,
                children = children,
            )

            "text" -> RcSceneNode.Text(
                modifiers = modifiers,
                text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                colorArgb = obj["colorArgb"]?.jsonPrimitive?.intOrNull ?: 0xFFFFFFFF.toInt(),
                fontSizeSp = obj["fontSizeSp"]?.jsonPrimitive?.floatOrNull ?: 14f,
                fontWeight = obj["fontWeight"]?.jsonPrimitive?.intOrNull ?: 400,
                italic = obj["italic"]?.jsonPrimitive?.booleanOrNull ?: false,
                textAlign = enumOrDefault(obj["textAlign"]?.jsonPrimitive?.contentOrNull, RcTextAlignKind.START),
                overflow = enumOrDefault(obj["overflow"]?.jsonPrimitive?.contentOrNull, RcTextOverflowKind.CLIP),
                maxLines = obj["maxLines"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE,
            )

            "spacer" -> RcSceneNode.Spacer(modifiers = modifiers)

            else -> RcSceneNode.Box(
                modifiers = modifiers,
                horizontalAlign = enumOrDefault(obj["horizontalAlign"]?.jsonPrimitive?.contentOrNull, RcHorizontalAlign.START),
                verticalAlign = enumOrDefault(obj["verticalAlign"]?.jsonPrimitive?.contentOrNull, RcVerticalAlign.TOP),
                children = children,
            )
        }
    }

    private fun parseModifier(obj: JsonObject): RcSceneModifier? {
        val type = obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: return null
        return when (type) {
            "padding" -> RcSceneModifier.Padding(
                left = obj["left"]?.jsonPrimitive?.floatOrNull ?: 0f,
                top = obj["top"]?.jsonPrimitive?.floatOrNull ?: 0f,
                right = obj["right"]?.jsonPrimitive?.floatOrNull ?: 0f,
                bottom = obj["bottom"]?.jsonPrimitive?.floatOrNull ?: 0f,
            )

            "background" -> RcSceneModifier.Background(
                argb = obj["argb"]?.jsonPrimitive?.intOrNull ?: 0,
            )

            "border" -> RcSceneModifier.Border(
                widthDp = obj["widthDp"]?.jsonPrimitive?.floatOrNull ?: 1f,
                cornerRadiusDp = obj["cornerRadiusDp"]?.jsonPrimitive?.floatOrNull ?: 0f,
                argb = obj["argb"]?.jsonPrimitive?.intOrNull ?: 0xFFFFFFFF.toInt(),
            )

            "clip_rounded" -> RcSceneModifier.ClipRounded(
                topStart = obj["topStart"]?.jsonPrimitive?.floatOrNull ?: 0f,
                topEnd = obj["topEnd"]?.jsonPrimitive?.floatOrNull ?: 0f,
                bottomEnd = obj["bottomEnd"]?.jsonPrimitive?.floatOrNull ?: 0f,
                bottomStart = obj["bottomStart"]?.jsonPrimitive?.floatOrNull ?: 0f,
            )

            "clip_rect" -> RcSceneModifier.ClipRect

            "width" -> RcSceneModifier.Width(
                kind = enumOrDefault(obj["kind"]?.jsonPrimitive?.contentOrNull, RcDimensionKind.WRAP),
                value = obj["value"]?.jsonPrimitive?.floatOrNull ?: 0f,
            )

            "height" -> RcSceneModifier.Height(
                kind = enumOrDefault(obj["kind"]?.jsonPrimitive?.contentOrNull, RcDimensionKind.WRAP),
                value = obj["value"]?.jsonPrimitive?.floatOrNull ?: 0f,
            )

            "click_host_action" -> {
                val name = obj["actionName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
                RcSceneModifier.ClickHostAction(
                    actionName = name,
                    payload = obj["payload"]?.jsonPrimitive?.contentOrNull,
                )
            }

            else -> null
        }
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, default: E): E =
        if (name.isNullOrBlank()) default
        else runCatching { enumValueOf<E>(name.trim().uppercase()) }.getOrDefault(default)
}
