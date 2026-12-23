package com.onda.seaglass.account

import org.json.JSONObject

/**
 * The free Premium trial, as the account service describes it (`membership.trial`) and as on the
 * iPhone (PremiumTrial.swift): seven days, once for each account, started by its owner; nothing is
 * paid and it ends by itself. [active]: Premium comes from the trial, not from a membership.
 * [endsAt] in milliseconds (0: never started).
 */
data class PremiumTrial(val available: Boolean, val active: Boolean, val endsAt: Long, val days: Int) {
    val ended: Boolean get() = !active && endsAt > 0

    companion object {
        fun read(membership: JSONObject?): PremiumTrial? = membership?.optJSONObject("trial")?.let { trial ->
            PremiumTrial(
                available = trial.optBoolean("available", false),
                active = trial.optBoolean("active", false),
                endsAt = trial.optLong("endsAt", 0L) * 1000,
                days = trial.optInt("days", 0),
            )
        }

        /**
         * Whether the Premium the service confirmed still holds: a trial's ends at its time, also
         * when the service can't be asked again.
         */
        fun premiumHolds(confirmed: Boolean, trial: PremiumTrial?, now: Long = System.currentTimeMillis()): Boolean =
            confirmed && (trial == null || !trial.active || now < trial.endsAt)
    }
}
