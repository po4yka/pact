// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * One fact of a result: a [ListItem] row with the view of a [StatusView] (docs/DESIGN.md §4, §9.4).
 *
 * A fact that Pact did not verify does not use [StatusRole.Verified], for example "A fresh check is
 * necessary" uses [StatusRole.Attention] (docs/DESIGN.md §4). The caller selects the role.
 *
 * The [ListItem] merges its children, so the row is one sensitive semantics node and TalkBack reads
 * the fact as one element. The status view in the row does not make a second node.
 */
@Composable
public fun FactListItem(fact: StatusContent, modifier: Modifier = Modifier) {
    ListItem(modifier = modifier.sensitiveData()) {
        StatusSurface(fact, Modifier.fillMaxWidth())
    }
}

/** In results, only the symbol of a confirmed fact needs the verified tone. */
@Composable
public fun ResultFactItem(fact: StatusContent, modifier: Modifier = Modifier) {
    if (fact.role != StatusRole.Verified || fact.detail != null) {
        FactListItem(fact, modifier)
        return
    }
    val colors = PactTheme.statusColors.colorOf(fact.role)
    ListItem(
        modifier = modifier.sensitiveData(),
        leadingContent = {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colors.container,
                contentColor = colors.content,
            ) {
                Icon(
                    painterResource(fact.symbol.drawable),
                    contentDescription = null,
                    modifier = Modifier.padding(8.dp),
                )
            }
        },
    ) {
        Text(fact.label, Modifier.sensitiveData(), style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The title of a section of a list, with the heading semantics (docs/DESIGN.md §9.3).
 *
 * The title uses the `titleMedium` type role.
 */
@Composable
public fun SectionTitle(title: String, modifier: Modifier = Modifier) {
    ListItem(modifier = modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Adds the fact list of a result to a lazy list: an optional [SectionTitle], then one
 * [FactListItem] for each fact (docs/DESIGN.md §4, §5.3, §9.4).
 *
 * The rows keep the order of [facts]. The caller gives the facts in the order of
 * docs/ARCHITECTURE.md §16.5: who answered, what was confirmed, how fresh the answer is, and how
 * current the key data is. The list does not sort, merge, or drop a fact (docs/DESIGN.md §1, item
 * 3).
 */
public fun LazyListScope.factList(facts: List<StatusContent>, title: String? = null) {
    if (title != null) {
        item(contentType = SECTION_TITLE_CONTENT_TYPE) { SectionTitle(title) }
    }
    val issue =
        facts.firstOrNull { it.role == StatusRole.Rejected }
            ?: facts.firstOrNull { it.role == StatusRole.Attention }
    if (issue != null) {
        item { FactHeadline(issue) }
    }
    items(facts, contentType = { FACT_CONTENT_TYPE }) { fact -> FactListItem(fact) }
}

/**
 * The fact that a result repeats before its fact list: the first rejected check, or else the first
 * fact that needs attention (docs/DESIGN.md §5.3). It shows the symbol and the specific reason of
 * that fact, with the heading semantics.
 */
@Composable
public fun FactHeadline(fact: StatusContent, modifier: Modifier = Modifier) {
    ListItem(
        modifier = modifier.semantics(mergeDescendants = true) { heading() }.sensitiveData(),
        leadingContent = { Icon(painterResource(fact.symbol.drawable), contentDescription = null) },
    ) {
        Text(
            fact.detail ?: fact.label,
            modifier = Modifier.sensitiveData(),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

private const val SECTION_TITLE_CONTENT_TYPE = "SectionTitle"
private const val FACT_CONTENT_TYPE = "Fact"
