package com.edenpractical.anchor

/** First-use presentation only. Never overrides existing data or starts permissions. */
internal object StarterWelcome {
    fun shouldOffer(firstInstallTime:Long,lastUpdateTime:Long,finished:Boolean,hasRecords:Boolean):Boolean =
        firstInstallTime > 0L && firstInstallTime == lastUpdateTime && !finished && !hasRecords
}
