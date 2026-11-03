package com.dmgallery.campfire.estimator.pdf

import android.content.Context

data class ContractorProfile(
    val companyName: String = DEFAULT_COMPANY_NAME,
    val address: String = DEFAULT_ADDRESS,
    val contactLine: String = DEFAULT_CONTACT,
    val disclaimer: String = DEFAULT_DISCLAIMER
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

        fun load(context: Context): ContractorProfile {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return ContractorProfile(
                companyName = prefs.getString(KEY_NAME, DEFAULT_COMPANY_NAME) ?: DEFAULT_COMPANY_NAME,
                address = prefs.getString(KEY_ADDRESS, DEFAULT_ADDRESS) ?: DEFAULT_ADDRESS,
                contactLine = prefs.getString(KEY_CONTACT, DEFAULT_CONTACT) ?: DEFAULT_CONTACT,
                disclaimer = prefs.getString(KEY_DISCLAIMER, DEFAULT_DISCLAIMER) ?: DEFAULT_DISCLAIMER
            )
        }

        fun save(context: Context, profile: ContractorProfile) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_NAME, profile.companyName.trim())
                .putString(KEY_ADDRESS, profile.address.trim())
                .putString(KEY_CONTACT, profile.contactLine.trim())
                .putString(KEY_DISCLAIMER, profile.disclaimer.trim())
                .apply()
        }
    }
}
