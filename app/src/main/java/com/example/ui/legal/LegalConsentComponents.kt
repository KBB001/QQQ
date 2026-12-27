package com.example.ui.legal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AppSettings
import com.example.domain.model.CookieConsentStatus
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider

/**
 * Checkbox row with individually underlined, clickable links for:
 * Условия использования, Политика конфиденциальности, Публичная оферта.
 */
@Composable
fun LegalAcceptanceCheckboxRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenDocument: (LegalDocumentType) -> Unit,
    modifier: Modifier = Modifier
) {
    val bodyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val linkColor = MaterialTheme.colorScheme.onSurface
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium
        )
    )

    val annotatedText = remember(bodyColor, linkStyles, onOpenDocument) {
        buildAnnotatedString {
            append("Я принимаю ")
            withLink(
                LinkAnnotation.Clickable(
                    tag = "terms_of_use",
                    styles = linkStyles,
                    linkInteractionListener = { onOpenDocument(LegalDocumentType.TERMS_OF_USE) }
                )
            ) {
                append("Условия использования")
            }
            append(", ")
            withLink(
                LinkAnnotation.Clickable(
                    tag = "privacy_policy",
                    styles = linkStyles,
                    linkInteractionListener = { onOpenDocument(LegalDocumentType.PRIVACY_POLICY) }
                )
            ) {
                append("Политику конфиденциальности")
            }
            append(" и ")
            withLink(
                LinkAnnotation.Clickable(
                    tag = "public_offer",
                    styles = linkStyles,
                    linkInteractionListener = { onOpenDocument(LegalDocumentType.PUBLIC_OFFER) }
                )
            ) {
                append("Публичную оферту")
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("legal_acceptance_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.primary,
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                uncheckedColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("legal_acceptance_checkbox")
        )
        Text(
            text = annotatedText,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = bodyColor,
                lineHeight = 20.sp
            ),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
        )
    }
}

/**
 * Stylized vector cookie emblem matching the warm amber cookie icon visual without relying on
 * system emoji fonts across emulators.
 */
@Composable
fun CookieBadgeIllustration(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(44.dp)) {
        val w = size.width
        val h = size.height
        val r = minOf(w, h) * 0.46f
        val center = Offset(w * 0.5f, h * 0.5f)

        // Base dough
        drawCircle(
            color = Color(0xFFD9944A),
            radius = r,
            center = center
        )
        // Warm inner highlight
        drawCircle(
            color = Color(0xFFE7AE67),
            radius = r * 0.84f,
            center = Offset(center.x - r * 0.08f, center.y - r * 0.08f)
        )
        // Soft rim shade
        drawCircle(
            color = Color(0xFFB56E2C),
            radius = r * 0.14f,
            center = Offset(center.x + r * 0.42f, center.y - r * 0.34f)
        )
        // Chocolate chips
        val chipColor = Color(0xFF5A3219)
        val chips = listOf(
            Offset(center.x - r * 0.34f, center.y - r * 0.24f) to r * 0.14f,
            Offset(center.x + r * 0.14f, center.y - r * 0.38f) to r * 0.11f,
            Offset(center.x - r * 0.04f, center.y + r * 0.02f) to r * 0.13f,
            Offset(center.x + r * 0.38f, center.y + r * 0.16f) to r * 0.14f,
            Offset(center.x - r * 0.32f, center.y + r * 0.34f) to r * 0.12f,
            Offset(center.x + r * 0.04f, center.y + r * 0.48f) to r * 0.09f
        )
        chips.forEach { (pt, radius) ->
            drawCircle(color = chipColor, radius = radius, center = pt)
        }
    }
}

/**
 * First-launch sequential consent flow:
 * Step 1: Terms of Use, Privacy Policy & Public Offer checkbox gate.
 * Step 2: Cookies consent sheet (Accept / Decline).
 */
@Composable
fun LegalConsentStartupFlow(
    settings: AppSettings,
    onAcceptLegalTerms: () -> Unit,
    onCookieDecision: (CookieConsentStatus) -> Unit
) {
    var activeDocument by remember { mutableStateOf<LegalDocumentType?>(null) }
    var checked by remember { mutableStateOf(false) }

    if (!settings.legalTermsAccepted) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.66f))
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .testTag("legal_terms_consent_card"),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Добро пожаловать в Sonora",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Перед началом работы ознакомьтесь с документами приложения.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LegalAcceptanceCheckboxRow(
                        checked = checked,
                        onCheckedChange = { checked = it },
                        onOpenDocument = { doc -> activeDocument = doc }
                    )

                    Button(
                        onClick = onAcceptLegalTerms,
                        enabled = checked,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("legal_terms_continue_button")
                    ) {
                        Text(
                            text = "Продолжить",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    } else if (settings.cookieConsentStatus == CookieConsentStatus.UNDECIDED) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(enabled = false, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            CookieConsentCard(
                onAccept = { onCookieDecision(CookieConsentStatus.ACCEPTED) },
                onDecline = { onCookieDecision(CookieConsentStatus.DECLINED) },
                onOpenPrivacyPolicy = { activeDocument = LegalDocumentType.PRIVACY_POLICY }
            )
        }
    }

    activeDocument?.let { docType ->
        LegalDocumentSheet(
            document = LegalDocuments.get(docType),
            onDismiss = { activeDocument = null }
        )
    }
}

@Composable
fun CookieConsentCard(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onOpenPrivacyPolicy: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .testTag("cookie_consent_card"),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        tonalElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CookieBadgeIllustration()

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = "Мы используем cookies",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            val descText = buildAnnotatedString {
                append(
                    "Приложение использует технические и функциональные cookies для улучшения вашего опыта и сохранения сессии при входе в YouTube Music. Подробнее в "
                )
                if (onOpenPrivacyPolicy != null) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "cookie_privacy_link",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium
                                )
                            ),
                            linkInteractionListener = { onOpenPrivacyPolicy() }
                        )
                    ) {
                        append("Политике конфиденциальности")
                    }
                    append(".")
                } else {
                    append("Политике конфиденциальности.")
                }
            }

            Text(
                text = descText,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = onAccept,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("cookie_consent_accept_button")
            ) {
                Text(
                    text = "Принять",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }

            OutlinedButton(
                onClick = onDecline,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("cookie_consent_decline_button")
            ) {
                Text(
                    text = "Отклонить",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookieConsentModalSheet(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null
    ) {
        CookieConsentCard(
            onAccept = onAccept,
            onDecline = onDecline,
            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalDocumentSheet(
    document: LegalDocument,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = document.type.title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = document.updatedDate,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = document.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                document.sections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = section.heading,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = section.body,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Button(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("legal_document_close_button")
            ) {
                Text("Закрыть", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalOverviewSheet(
    termsAccepted: Boolean,
    cookieStatus: CookieConsentStatus,
    onOpenDocument: (LegalDocumentType) -> Unit,
    onOpenCookieSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val cookieLabel = when (cookieStatus) {
        CookieConsentStatus.ACCEPTED -> "Приняты"
        CookieConsentStatus.DECLINED -> "Отклонены"
        CookieConsentStatus.UNDECIDED -> "Не выбрано"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Правовая информация",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (termsAccepted) {
                        "Условия, политика и оферта приняты"
                    } else {
                        "Вы можете ознакомиться с документами ниже"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (termsAccepted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            SonoraCard(modifier = Modifier.fillMaxWidth()) {
                LegalDocumentType.entries.forEachIndexed { idx, docType ->
                    SonoraSettingsActionRow(
                        title = docType.title,
                        subtitle = LegalDocuments.get(docType).summary,
                        valueText = "Открыть",
                        icon = SonoraIcons.Shield,
                        onClick = { onOpenDocument(docType) },
                        modifier = Modifier.testTag("legal_doc_row_${docType.name}")
                    )
                    if (idx < LegalDocumentType.entries.lastIndex) {
                        SonoraSettingsDivider()
                    }
                }
                SonoraSettingsDivider()
                SonoraSettingsActionRow(
                    title = "Использование cookies",
                    subtitle = "Изменить выбор для функциональных cookies",
                    valueText = cookieLabel,
                    icon = SonoraIcons.Lock,
                    onClick = onOpenCookieSettings,
                    modifier = Modifier.testTag("legal_open_cookie_sheet_row")
                )
            }
        }
    }
}
