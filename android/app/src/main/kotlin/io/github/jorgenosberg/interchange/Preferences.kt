package io.github.jorgenosberg.interchange

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class Preferences(
    /** Target ids hidden from the chooser and the rule target menu. Existing rules to them still route. */
    val hiddenTargets: Set<String> = emptySet(),
    /** Where links that match no rule go. Null shows the chooser. */
    val fallbackTarget: String? = null,
    val fallbackPrivate: Boolean = false,
    /** Strip known tracking parameters before routing and opening. */
    val cleanTracking: Boolean = false,
)

fun decodePreferences(text: String): Preferences = runCatching {
    val o = Json.parseToJsonElement(text) as JsonObject
    Preferences(
        hiddenTargets = (o["hiddenTargets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet(),
        fallbackTarget = (o["fallbackTarget"] as? JsonPrimitive)?.contentOrNull,
        fallbackPrivate = (o["fallbackPrivate"] as? JsonPrimitive)?.booleanOrNull ?: false,
        cleanTracking = (o["cleanTracking"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}.getOrDefault(Preferences())

fun encodePreferences(p: Preferences): String = buildJsonObject {
    put("hiddenTargets", JsonArray(p.hiddenTargets.sorted().map(::JsonPrimitive)))
    p.fallbackTarget?.let { put("fallbackTarget", it) }
    put("fallbackPrivate", p.fallbackPrivate)
    put("cleanTracking", p.cleanTracking)
}.toString()

/** Targets to offer in the chooser. Falls back to all of them so hiding everything can't leave it empty. */
fun visibleTargets(all: List<Target>, hidden: Set<String>): List<Target> =
    all.filter { it.id !in hidden }.ifEmpty { all }
