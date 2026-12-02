// SPDX-License-Identifier: MPL-2.0

// The preview tool calls the private preview functions; the code does not.
@file:Suppress("UnusedPrivateFunction")

package dev.po4yka.pact.core.designsystem

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

// The previews of the shared components. Only debug builds compile this file. The sample data is
// not a mapping of the Rust core: the trust state rows are the candidates of docs/DESIGN.md §3.2.

@Composable
private fun candidateTrustStates(): List<StatusContent> =
    listOf(
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Verified,
            stringResource(R.string.preview_trust_verified),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.Help,
            stringResource(R.string.preview_trust_unverified),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.Sync,
            stringResource(R.string.preview_trust_change_pending),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.History,
            stringResource(R.string.preview_trust_stale),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.PauseCircle,
            stringResource(R.string.preview_trust_suspended),
        ),
        StatusContent(
            StatusRole.Rejected,
            StatusSymbol.Block,
            stringResource(R.string.preview_trust_revoked),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.Sync,
            stringResource(R.string.preview_trust_recovery_pending),
        ),
    )

/** Sample facts in the order of docs/ARCHITECTURE.md §16.5. The last fact is not verified. */
@Composable
private fun sampleFacts(): List<StatusContent> =
    listOf(
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.HowToReg,
            stringResource(R.string.preview_fact_keys),
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Smartphone,
            stringResource(R.string.preview_fact_device),
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Description,
            stringResource(R.string.preview_fact_request),
        ),
        StatusContent(
            StatusRole.Verified,
            StatusSymbol.Schedule,
            stringResource(R.string.preview_fact_fresh),
        ),
        StatusContent(
            StatusRole.Attention,
            StatusSymbol.Warning,
            stringResource(R.string.preview_fact_check),
            detail = stringResource(R.string.preview_fact_check_detail),
        ),
    )

@Preview(name = "Status views, light")
@Preview(name = "Status views, dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StatusViewPreview() {
    PactTheme {
        Surface {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (status in candidateTrustStates()) StatusView(status)
                StatusView(sampleFacts().last())
            }
        }
    }
}

@Preview(name = "Fact list")
@Preview(name = "Fact list, large text", fontScale = 2f)
@Composable
private fun FactListPreview() {
    val facts = sampleFacts()
    val title = stringResource(R.string.preview_section_result)
    PactTheme { Surface { LazyColumn { factList(facts, title = title) } } }
}

@Preview(name = "Terms")
@Preview(name = "Terms, dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TermsPreview() {
    PactTheme {
        Surface {
            Column {
                SectionTitle(stringResource(R.string.preview_section_terms))
                TermsRow(
                    title = stringResource(R.string.preview_term_amount),
                    value = stringResource(R.string.preview_value_amount),
                    style = TermsValueStyle.Amount,
                )
                TermsRow(
                    title = stringResource(R.string.preview_term_payee),
                    value = stringResource(R.string.preview_value_payee),
                )
                TermsRow(
                    title = stringResource(R.string.preview_term_account),
                    value = stringResource(R.string.preview_value_account),
                    style = TermsValueStyle.TabularFigures,
                )
                TermsRow(
                    title = stringResource(R.string.preview_term_purpose),
                    value = stringResource(R.string.preview_value_purpose),
                )
                TermsRow(
                    title = stringResource(R.string.preview_term_answer_by),
                    value = stringResource(R.string.preview_value_answer_by),
                    style = TermsValueStyle.TabularFigures,
                )
            }
        }
    }
}

@Preview(name = "Contact header")
@Preview(name = "Contact header, dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ContactHeaderPreview() {
    PactTheme {
        Surface {
            ContactHeader(
                localName = stringResource(R.string.preview_contact_name),
                deviceName = stringResource(R.string.preview_contact_device),
                status = candidateTrustStates().first(),
            )
        }
    }
}
