package com.dmgallery.campfire.estimator.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
                    "Appears on client-ready PDF estimates and invoices.",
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
                    val updated = ContractorProfile(
                        companyName = companyName.ifBlank { ContractorProfile.DEFAULT_COMPANY_NAME },
                        address = address.ifBlank { ContractorProfile.DEFAULT_ADDRESS },
                        contactLine = contactLine.ifBlank { ContractorProfile.DEFAULT_CONTACT },
                        disclaimer = disclaimer.ifBlank { ContractorProfile.DEFAULT_DISCLAIMER }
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
