package com.instagrum.local.simulation

internal data class LiveCue(val label: String, val strength: Double, val duration: Double)

internal object LiveGrowth {
    private val giveaway = Regex("\\b(giveaway|give away|giving away|gifting|winner|win a|free (?:ps5|playstation|iphone|ipad|xbox|airpods|gift))\\b", RegexOption.IGNORE_CASE)
    private val raid = Regex("\\b(raid|raided|raiding|another creator (?:shared|posted|joined)|creator shared my live|someone shared my live)\\b", RegexOption.IGNORE_CASE)
    private val shared = Regex("\\b(live link|posted the link|shared the link|announced (?:it |the live |this )?(?:on|to)|link in bio|youtube|tiktok|twitter|x\\.com|discord|telegram|reddit|facebook)\\b", RegexOption.IGNORE_CASE)
    private val event = Regex("\\b(event|premiere|launch|drop|reveal|q&a|ama|interview|collab|guest|tournament|match|concert|raid|birthday|anniversary|milestone)\\b", RegexOption.IGNORE_CASE)

    fun detect(text: String): LiveCue? {
        if (text.isBlank()) return null
        return when {
            giveaway.containsMatchIn(text) -> LiveCue("Giveaway", 2.4, 210.0)
            raid.containsMatchIn(text) -> LiveCue("Raid", 2.05, 110.0)
            shared.containsMatchIn(text) -> LiveCue("Live shared", 1.9, 180.0)
            event.containsMatchIn(text) -> LiveCue("Event", 1.55, 150.0)
            else -> null
        }
    }

    fun fromTitle(title: String): LiveCue? = detect(title)
}
