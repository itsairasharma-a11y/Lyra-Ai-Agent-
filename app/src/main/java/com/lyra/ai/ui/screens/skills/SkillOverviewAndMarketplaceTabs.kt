package com.lyra.ai.ui.screens.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.IconTile
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.OutlinedNeumorphicButton
import com.lyra.ai.ui.components.SectionHeader
import com.lyra.ai.ui.components.YellowBadge
import com.lyra.ai.ui.theme.LyraThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillOverviewTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val approvedCount = state.installedSkills.count { it.approved && it.enabled }
    val quarantinedCount = state.installedSkills.count { it.trustState == SkillTrustState.BLOCKED_QUARANTINED }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconTile(icon = Icons.Outlined.Extension, selected = false)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("LYRA Dynamic Skill Ecosystem", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text(
                                "Installed: ${state.installedSkills.size} · Active: $approvedCount · Quarantined: $quarantinedCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.cyanGlow
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedNeumorphicButton("Marketplace", leadingIcon = Icons.Outlined.Search, onClick = { viewModel.selectTab(SkillCenterTab.MARKETPLACE) })
                        OutlinedNeumorphicButton("Import ZIP/URL", leadingIcon = Icons.Outlined.Link, onClick = { viewModel.selectTab(SkillCenterTab.IMPORT) })
                        OutlinedNeumorphicButton("Studio", leadingIcon = Icons.Outlined.Code, onClick = { viewModel.selectTab(SkillCenterTab.STUDIO) })
                        OutlinedNeumorphicButton("Security", leadingIcon = Icons.Outlined.Shield, onClick = { viewModel.selectTab(SkillCenterTab.SECURITY) })
                    }
                }
            }
        }

        item { SectionHeader("GEMINI SKILL BRAIN ADVISOR") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Goal batayein (e.g. 'Build an Android APK' ya 'Analyze CSV with Python'). LYRA required capabilities, matching skills aur missing GitHub repos suggest karega.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = state.advisorGoalInput,
                        onValueChange = viewModel::onAdvisorGoalChange,
                        label = { Text("What capability do you need?") },
                        placeholder = { Text("Build an Android APK...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("skill_advisor_goal_input")
                    )
                    GradientButton(
                        text = if (state.isAdvising) "Analyzing with Gemini..." else "Analyze & Recommend Skills",
                        leadingIcon = Icons.Outlined.AutoAwesome,
                        enabled = !state.isAdvising,
                        onClick = viewModel::analyzeGoalWithGemini,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "skill_advisor_analyze_btn"
                    )
                    state.advisorRecommendation?.let { rec ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(rec.summary, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                        if (rec.requiredCapabilities.isNotEmpty()) {
                            Text(
                                "Required: ${rec.requiredCapabilities.joinToString(" · ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.cyanGlow
                            )
                        }
                        if (rec.matchingInstalled.isNotEmpty()) {
                            Text("Matching Installed Skills:", style = MaterialTheme.typography.labelLarge, color = palette.success)
                            rec.matchingInstalled.forEach { m ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${m.manifest.name} (${m.manifest.runtimeType.badge})", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                                    TextButton(
                                        onClick = { viewModel.openRunDialog(m) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) { Text("Run", color = palette.accentEnd) }
                                }
                            }
                        }
                        if (rec.suggestedMarketplaceRepos.isNotEmpty()) {
                            Text("Recommended from GitHub:", style = MaterialTheme.typography.labelLarge, color = palette.accentPurple)
                            rec.suggestedMarketplaceRepos.take(4).forEach { repo ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(repo.fullName, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                                        Text("★ ${repo.stars} · ${repo.description.take(70)}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    TextButton(
                                        onClick = { viewModel.inspectRepo(repo) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) { Text("Inspect", color = palette.accentEnd) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillMarketplaceTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChange,
                        label = { Text("Search GitHub Skills (SKILL.md, python, termux, api)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("marketplace_search_input")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("stars" to "Most Stars", "updated" to "Recently Updated", "forks" to "Most Forks").forEach { (key, label) ->
                            FilterChip(
                                selected = state.searchSort == key,
                                onClick = { viewModel.onSearchSortChange(key) },
                                label = { Text(label) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            )
                        }
                    }
                    GradientButton(
                        text = if (state.isSearching) "Searching GitHub..." else "Search Repositories",
                        leadingIcon = Icons.Outlined.Search,
                        enabled = !state.isSearching,
                        onClick = { viewModel.searchMarketplace(resetPage = true) },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "marketplace_search_btn"
                    )
                }
            }
        }

        if (state.isSearching) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accentEnd)
                }
            }
        } else if (state.marketplaceRepos.isEmpty()) {
            item {
                NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Search results yahan dikhenge. Upar query daal kar Search tap karein.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }
        } else {
            items(state.marketplaceRepos, key = { it.fullName }) { repo ->
                MarketplaceRepoCard(
                    repo = repo,
                    onInspect = { viewModel.inspectRepo(repo) },
                    onStage = { viewModel.stageFromUrl(repo.htmlUrl) }
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedNeumorphicButton(
                        text = "Prev Page",
                        enabled = state.searchPage > 1 && !state.isSearching,
                        onClick = { viewModel.searchMarketplace(pageOverride = (state.searchPage - 1).coerceAtLeast(1)) }
                    )
                    Text("Page ${state.searchPage}", style = MaterialTheme.typography.labelLarge, color = palette.cyanGlow)
                    OutlinedNeumorphicButton(
                        text = "Next Page",
                        enabled = state.marketplaceRepos.size >= 15 && !state.isSearching,
                        onClick = { viewModel.searchMarketplace(pageOverride = state.searchPage + 1) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketplaceRepoCard(
    repo: GitHubRepoSummary,
    onInspect: () -> Unit,
    onStage: () -> Unit
) {
    val palette = LyraThemeTokens.palette
    NeumorphicCard(modifier = Modifier.fillMaxWidth(), onClick = onInspect) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(repo.fullName, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                YellowBadge(repo.detectedSkillKind)
            }
            Text(repo.description, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = palette.yellowBadge, modifier = Modifier.size(15.dp))
                    Text("${repo.stars} · ${repo.language}", style = MaterialTheme.typography.bodySmall, color = palette.cyanGlow)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onInspect, modifier = Modifier.minimumInteractiveComponentSize()) { Text("Inspect", color = palette.cyanGlow) }
                    TextButton(onClick = onStage, modifier = Modifier.minimumInteractiveComponentSize()) { Text("Import", color = palette.accentEnd, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
fun SkillGithubTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val acc = state.githubAccount
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (acc.connected) "Connected: @${acc.username}" else "Not Connected (Public Unauthenticated)",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (acc.connected) palette.success else palette.textPrimary
                            )
                            Text(
                                text = "Rate Limit: ${acc.rateLimit.remaining} / ${acc.rateLimit.limit} remaining" +
                                    if (acc.maskedToken.isNotBlank()) " · PAT ${acc.maskedToken}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                        IconButtonRefreshRate(onClick = viewModel::refreshRateLimit)
                    }

                    OutlinedTextField(
                        value = state.githubTokenInput,
                        onValueChange = viewModel::onGithubTokenChange,
                        label = { Text("GitHub Personal Access Token (PAT)") },
                        placeholder = { Text("github_pat_... (stored in AndroidKeyStore)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("github_pat_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable { viewModel.onIncludePrivateChange(!state.includePrivateRepos) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow Private Repository Search & Import", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                            Text("Authenticated token se private repos bhi import ho sakenge.", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        Switch(checked = state.includePrivateRepos, onCheckedChange = viewModel::onIncludePrivateChange)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        GradientButton(
                            text = if (state.isConnectingGithub) "Connecting..." else "Save & Verify",
                            enabled = !state.isConnectingGithub,
                            onClick = viewModel::connectGithub,
                            modifier = Modifier.weight(1f),
                            testTag = "github_connect_btn"
                        )
                        if (acc.connected) {
                            OutlinedNeumorphicButton(
                                text = "Disconnect",
                                onClick = viewModel::disconnectGithub,
                                modifier = Modifier.weight(1f),
                                testTag = "github_disconnect_btn"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconButtonRefreshRate(onClick: () -> Unit) {
    val palette = LyraThemeTokens.palette
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.iconTile)
            .clickable(onClick = onClick)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh GitHub Rate Limit", tint = palette.accentEnd, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SkillImportTab(
    state: SkillCenterUiState,
    viewModel: SkillCenterViewModel
) {
    val palette = LyraThemeTokens.palette
    val context = LocalContext.current
    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.stageFromLocalUri(context, uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionHeader("IMPORT FROM GITHUB / URL") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Supported: 'owner/repo', full GitHub Repo URL, GitHub Release zipball, direct HTTPS '.zip' archive, ya direct 'SKILL.md' / 'skill.json' URL.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = state.importInput,
                        onValueChange = viewModel::onImportInputChange,
                        label = { Text("Repository URL, slug, or ZIP URL") },
                        placeholder = { Text("https://github.com/owner/skill-repo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("import_skill_url_input")
                    )
                    GradientButton(
                        text = "Download, Inspect & Scan",
                        leadingIcon = Icons.Outlined.Download,
                        enabled = !state.isStaging,
                        onClick = { viewModel.stageFromUrl() },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "import_skill_stage_btn"
                    )
                }
            }
        }

        item { SectionHeader("IMPORT LOCAL PACKAGE (SAF PICKER)") }
        item {
            NeumorphicCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Zero-permission Android Document Picker se local .zip skill package, SKILL.md, ya lyra-skill.json import karein. ZipSlip aur static scan automatically run hoga.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    OutlinedNeumorphicButton(
                        text = "Choose Local .zip / SKILL.md / .json",
                        leadingIcon = Icons.Outlined.FolderOpen,
                        enabled = !state.isStaging,
                        onClick = {
                            docLauncher.launch(
                                arrayOf(
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/json",
                                    "text/markdown",
                                    "text/plain"
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "import_local_file_btn"
                    )
                }
            }
        }
    }
}
