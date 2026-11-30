package com.dmgallery.campfire.estimator.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun ContractorProfileDialog(
    onDismiss: () -> Unit,
    onSaved: (ContractorProfile) -> Unit = {}
) {
    val context = LocalContext.current
    val initial = remember { ContractorProfile.load(context) }

    var companyName by remember { mutableStateOf(initial.companyName) }
    var address by remember { mutableStateOf(initial.address) }
    var contactLine by remember { mutableStateOf(initial.contactLine) }
    var disclaimer by remember { mutableStateOf(initial.disclaimer) }
    var defaultRateStr by remember {
        mutableStateOf(
            if (initial.defaultHourlyRate > 0.0) {
                if (initial.defaultHourlyRate % 1.0 == 0.0) initial.defaultHourlyRate.toInt().toString()
                else initial.defaultHourlyRate.toString()
            } else ""
        )
    }
    var defaultMarkupStr by remember {
        mutableStateOf(if (initial.defaultMarkupPct > 0.0) "${com.dmgallery.campfire.estimator.Money.round(initial.defaultMarkupPct * 100.0)}" else "")
    }
    var defaultTaxStr by remember {
        mutableStateOf(if (initial.defaultTaxPct > 0.0) "${com.dmgallery.campfire.estimator.Money.round(initial.defaultTaxPct * 100.0)}" else "")
    }
    var showTradeRates by remember { mutableStateOf(initial.tradeRateOverrides.isNotEmpty()) }
    val tradeKeys = remember {
        listOf(
            "carpenter" to "Carpenter / Framing / Siding",
            "painter" to "Painter",
            "drywall" to "Drywall",
            "roofer" to "Roofing",
            "laborer" to "Labor / Demo / Cleanup",
            "plumber" to "Plumbing",
            "electrician" to "Electrical"
        )
    }
    val tradeRateInputs = remember {
        mutableStateMapOf<String, String>().apply {
            tradeKeys.forEach { (k, _) ->
                val v = initial.tradeRateOverrides[k]
                put(
                    k,
                    if (v != null && v > 0.0) {
                        if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
                    } else ""
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Contractor Business Profile", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Appears on client-ready PDF estimates and sets your default labor rates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = companyName,
                    onValueChange = { companyName = it },
                    label = { Text("Company / Business Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Mailing / Shop Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = contactLine,
                    onValueChange = { contactLine = it },
                    label = { Text("Email · Phone · Website") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = defaultRateStr,
                    onValueChange = { defaultRateStr = it },
                    label = { Text("Default Hourly Labor Rate ($/hr)") },
                    placeholder = { Text("Blank = built-in per-trade defaults") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = defaultMarkupStr,
                        onValueChange = { defaultMarkupStr = it },
                        label = { Text("Default Markup (%)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = defaultTaxStr,
                        onValueChange = { defaultTaxStr = it },
                        label = { Text("Sales Tax (%)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }

                TextButton(
                    onClick = { showTradeRates = !showTradeRates },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(if (showTradeRates) "Hide per-trade rate overrides" else "Set per-trade rate overrides (optional)")
                }

                if (showTradeRates) {
                    tradeKeys.forEach { (k, label) ->
                        OutlinedTextField(
                            value = tradeRateInputs[k] ?: "",
                            onValueChange = { tradeRateInputs[k] = it },
                            label = { Text("$label ($/hr)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = disclaimer,
                    onValueChange = { disclaimer = it },
                    label = { Text("Disclaimer / Validity Clause") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedDefaultRate = defaultRateStr.trim().toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
                    val parsedMarkupPct = defaultMarkupStr.trim().toDoubleOrNull()?.takeIf { it > 0.0 }?.let { (it / 100.0).coerceIn(0.0, 1.0) } ?: 0.0
                    val parsedTaxPct = defaultTaxStr.trim().toDoubleOrNull()?.takeIf { it > 0.0 }?.let { (it / 100.0).coerceIn(0.0, 0.5) } ?: 0.0
                    val parsedTradeRates = tradeRateInputs.mapNotNull { (k, v) ->
                        val num = v.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
                        if (num != null) k to num else null
                    }.toMap()
                    val updated = ContractorProfile(
                        companyName = companyName.ifBlank { ContractorProfile.DEFAULT_COMPANY_NAME },
                        address = address.ifBlank { ContractorProfile.DEFAULT_ADDRESS },
                        contactLine = contactLine.ifBlank { ContractorProfile.DEFAULT_CONTACT },
                        disclaimer = disclaimer.ifBlank { ContractorProfile.DEFAULT_DISCLAIMER },
                        defaultHourlyRate = parsedDefaultRate,
                        tradeRateOverrides = parsedTradeRates,
                        defaultMarkupPct = parsedMarkupPct,
                        defaultTaxPct = parsedTaxPct
                    )
                    ContractorProfile.save(context, updated)
                    onSaved(updated)
                    onDismiss()
                }
            ) {
                Text("SAVE PROFILE")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL")
            }
        }
    )
}
