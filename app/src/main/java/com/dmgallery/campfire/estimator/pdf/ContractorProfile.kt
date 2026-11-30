package com.dmgallery.campfire.estimator.pdf

import android.content.Context
import org.json.JSONObject

data class ContractorProfile(
    val companyName: String = DEFAULT_COMPANY_NAME,
    val address: String = DEFAULT_ADDRESS,
    val contactLine: String = DEFAULT_CONTACT,
    val disclaimer: String = DEFAULT_DISCLAIMER,
    /** Contractor's default hourly labor rate ($/hr). 0.0 means use built-in per-trade defaults. */
    val defaultHourlyRate: Double = 0.0,
    /** Optional per-trade hourly rate overrides keyed by canonical trade (e.g. "carpenter", "painter", "plumber"). */
    val tradeRateOverrides: Map<String, Double> = emptyMap(),
    /** Optional default markup rate as decimal (e.g. 0.15 for 15%). 0.0 = no default markup. */
    val defaultMarkupPct: Double = 0.0,
    /** Optional default sales tax rate on materials as decimal (e.g. 0.055 for 5.5%). 0.0 = no default tax. */
    val defaultTaxPct: Double = 0.0
) {
    companion object {
        const val DEFAULT_COMPANY_NAME = "Hillridge Acres LLC"
        const val DEFAULT_ADDRESS = "PO box 208 Hiram Maine 04041"
        const val DEFAULT_CONTACT = "hillridgehq@gmail.com · +1 (207) 625-7500 · Www.hillridgeacres.com"
        const val DEFAULT_DISCLAIMER =
            "This estimate is valid for 30 days. Prices are subject to change based on material availability, market conditions, project specifications, and other factors."

        private const val PREFS_NAME = "contractor_profile_prefs"
        private const val KEY_NAME = "company_name"
        private const val KEY_ADDRESS = "address"
        private const val KEY_CONTACT = "contact_line"
        private const val KEY_DISCLAIMER = "disclaimer"
        private const val KEY_DEFAULT_RATE = "default_hourly_rate"
        private const val KEY_TRADE_RATES = "trade_rate_overrides_json"
        private const val KEY_DEFAULT_MARKUP_PCT = "default_markup_pct"
        private const val KEY_DEFAULT_TAX_PCT = "default_tax_pct"

        fun load(context: Context): ContractorProfile {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rate = prefs.getFloat(KEY_DEFAULT_RATE, 0f).toDouble().takeIf { it > 0.0 } ?: 0.0
            val markupPct = prefs.getFloat(KEY_DEFAULT_MARKUP_PCT, 0f).toDouble().takeIf { it > 0.0 } ?: 0.0
            val taxPct = prefs.getFloat(KEY_DEFAULT_TAX_PCT, 0f).toDouble().takeIf { it > 0.0 } ?: 0.0
            val overrides = mutableMapOf<String, Double>()
            val rawJson = prefs.getString(KEY_TRADE_RATES, null)
            if (!rawJson.isNullOrBlank()) {
                try {
                    val obj = JSONObject(rawJson)
                    obj.keys().forEach { k ->
                        val v = obj.optDouble(k, 0.0)
                        if (v > 0.0) overrides[k.lowercase()] = v
                    }
                } catch (_: Exception) {}
            }
            return ContractorProfile(
                companyName = prefs.getString(KEY_NAME, DEFAULT_COMPANY_NAME) ?: DEFAULT_COMPANY_NAME,
                address = prefs.getString(KEY_ADDRESS, DEFAULT_ADDRESS) ?: DEFAULT_ADDRESS,
                contactLine = prefs.getString(KEY_CONTACT, DEFAULT_CONTACT) ?: DEFAULT_CONTACT,
                disclaimer = prefs.getString(KEY_DISCLAIMER, DEFAULT_DISCLAIMER) ?: DEFAULT_DISCLAIMER,
                defaultHourlyRate = rate,
                tradeRateOverrides = overrides,
                defaultMarkupPct = markupPct,
                defaultTaxPct = taxPct
            )
        }

        fun save(context: Context, profile: ContractorProfile) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val overridesObj = JSONObject()
            profile.tradeRateOverrides
                .filter { (_, v) -> v > 0.0 }
                .forEach { (k, v) -> overridesObj.put(k.lowercase(), v) }
            prefs.edit()
                .putString(KEY_NAME, profile.companyName.trim())
                .putString(KEY_ADDRESS, profile.address.trim())
                .putString(KEY_CONTACT, profile.contactLine.trim())
                .putString(KEY_DISCLAIMER, profile.disclaimer.trim())
                .putFloat(KEY_DEFAULT_RATE, profile.defaultHourlyRate.coerceAtLeast(0.0).toFloat())
                .putString(KEY_TRADE_RATES, overridesObj.toString())
                .putFloat(KEY_DEFAULT_MARKUP_PCT, profile.defaultMarkupPct.coerceIn(0.0, 1.0).toFloat())
                .putFloat(KEY_DEFAULT_TAX_PCT, profile.defaultTaxPct.coerceIn(0.0, 0.5).toFloat())
                .apply()
        }
    }
}
