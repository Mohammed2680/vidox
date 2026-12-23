package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.VidoxIconBadge
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.VidoxIcons
import com.example.ui.theme.VidoxTokens

internal const val VIDOX_DEVELOPER_NAME = "MTSOFT"
internal const val VIDOX_SUPPORT_EMAIL = "mtaltawaf23@gmail.com"
internal const val VIDOX_PRIVACY_LAST_UPDATED_AR = "آخر تحديث: 23 ديسمبر 2026"
internal const val VIDOX_PRIVACY_LAST_UPDATED_EN = "Last updated: December 23, 2026"

internal fun resolveInstalledVersionName(context: Context): String {
    return runCatching {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        pkgInfo.versionName?.takeIf { it.isNotBlank() }
    }.getOrNull() ?: BuildConfig.VERSION_NAME
}

internal fun buildSupportEmailIntent(
    email: String = VIDOX_SUPPORT_EMAIL,
    subject: String = "VIDOX Support"
): Intent {
    return Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:$email")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
}

private fun launchSupportEmail(context: Context, isArabic: Boolean) {
    val subject = if (isArabic) "تواصل مع دعم VIDOX" else "VIDOX Support"
    val intent = buildSupportEmailIntent(VIDOX_SUPPORT_EMAIL, subject).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        val msg = if (isArabic) {
            "لا يوجد تطبيق بريد إلكتروني متاح. البريد: $VIDOX_SUPPORT_EMAIL"
        } else {
            "No email app available. Email: $VIDOX_SUPPORT_EMAIL"
        }
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }
}

@Composable
fun AboutVidoxScreen(
    onBack: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val strings = LocalAppStrings.current
    val isArabic = strings.isArabic
    val versionName = remember(context) { resolveInstalledVersionName(context) }

    BackHandler(onBack = onBack)

    val features = remember(isArabic) {
        if (isArabic) {
            listOf(
                VidoxIcons.Download to "تحميل الفيديوهات والصور من المنصات المدعومة.",
                VidoxIcons.MusicNote to "استخراج وحفظ الملفات الصوتية.",
                VidoxIcons.Quality to "اختيار جودة الفيديو والصوت المتاحة.",
                VidoxIcons.Video to "مشغل فيديو وموسيقى مدمج.",
                VidoxIcons.FolderOpen to "إدارة الملفات والتنزيلات بسهولة.",
                VidoxIcons.Palette to "واجهة استخدام عصرية وسهلة.",
                VidoxIcons.Verified to "لا يتطلب إنشاء حساب أو تسجيل الدخول."
            )
        } else {
            listOf(
                VidoxIcons.Download to "Download videos and photos from supported platforms.",
                VidoxIcons.MusicNote to "Extract and save audio files.",
                VidoxIcons.Quality to "Choose available video and audio qualities.",
                VidoxIcons.Video to "Built-in video and music player.",
                VidoxIcons.FolderOpen to "Manage files and downloads easily.",
                VidoxIcons.Palette to "Modern and easy-to-use interface.",
                VidoxIcons.Verified to "No account or sign-in required."
            )
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
        ) {
            SubScreenTopBar(
                title = if (isArabic) "حول التطبيق" else "About VIDOX",
                onBack = onBack,
                backTestTag = "about_back_button"
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("about_vidox_list"),
                contentPadding = PaddingValues(
                    horizontal = VidoxTokens.ScreenHorizontal,
                    vertical = VidoxTokens.ScreenVertical
                ),
                verticalArrangement = Arrangement.spacedBy(VidoxTokens.CardGap)
            ) {
                // Hero Brand & Description Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                tonalElevation = 2.dp,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier.size(78.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_safi_foreground_1797551605129),
                                    contentDescription = if (isArabic) "شعار تطبيق VIDOX" else "VIDOX app logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(22.dp))
                                )
                            }

                            Text(
                                text = "VIDOX | فيدوكس",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                                ) {
                                    Text(
                                        text = "v$versionName",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                            .testTag("about_version_badge")
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(VidoxTokens.RadiusPill),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                                ) {
                                    Text(
                                        text = VIDOX_DEVELOPER_NAME,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = if (isArabic) {
                                    "تطبيق VIDOX هو تطبيق ذكي ومتطور يتيح لك تحميل وحفظ الفيديوهات والمقاطع الصوتية من منصات التواصل الاجتماعي المدعومة، بسهولة وسرعة من مكان واحد."
                                } else {
                                    "VIDOX is a smart, modern app that lets you download and save videos and audio clips from supported social media platforms quickly and easily in one place."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = if (isArabic) {
                                    "صُمم VIDOX ليمنحك تجربة استخدام بسيطة وسلسة، مع أدوات متطورة لإدارة التنزيلات وتشغيل الوسائط والاستمتاع بالمحتوى المحفوظ في أي وقت."
                                } else {
                                    "VIDOX is designed to give you a smooth, simple experience with advanced tools to manage downloads, play media, and enjoy your saved content anytime."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Features Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (isArabic) "مميزات التطبيق" else "App Features",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            features.forEach { (icon, text) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // App Info Metadata Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (isArabic) "معلومات التطبيق" else "App Information",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            AboutInfoRow(
                                label = if (isArabic) "اسم التطبيق" else "App Name",
                                value = "VIDOX",
                                valueTestTag = "about_app_name_value"
                            )
                            AboutInfoRow(
                                label = if (isArabic) "الإصدار" else "Version",
                                value = versionName,
                                mono = true,
                                valueTestTag = "about_app_version_value"
                            )
                            AboutInfoRow(
                                label = if (isArabic) "المطور" else "Developer",
                                value = VIDOX_DEVELOPER_NAME,
                                valueTestTag = "about_developer_value"
                            )
                        }
                    }
                }

                // Privacy Policy & Contact Us Actions Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AboutActionRow(
                                icon = VidoxIcons.Policy,
                                title = if (isArabic) "سياسة الخصوصية" else "Privacy Policy",
                                subtitle = if (isArabic) {
                                    "اطلع على سياسة الخصوصية كاملة"
                                } else {
                                    "Read the complete privacy policy"
                                },
                                onClick = onOpenPrivacyPolicy,
                                testTag = "about_privacy_policy_row"
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                            AboutActionRow(
                                icon = VidoxIcons.Email,
                                title = if (isArabic) "تواصل معنا" else "Contact Us",
                                subtitle = VIDOX_SUPPORT_EMAIL,
                                subtitleIsLtrMono = true,
                                onClick = { launchSupportEmail(context, isArabic) },
                                testTag = "about_contact_email_row"
                            )
                        }
                    }
                }

                // Copyright Footer
                item {
                    Text(
                        text = if (isArabic) {
                            "جميع الحقوق محفوظة © 2026 MTSOFT"
                        } else {
                            "All rights reserved © 2026 MTSOFT"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("about_copyright_footer")
                    )
                }
            }
        }
    }
}

private data class PrivacySection(
    val number: Int,
    val title: String,
    val paragraphs: List<String>,
    val bullets: List<String> = emptyList(),
    val showContactEmail: Boolean = false
)

@Composable
fun PrivacyPolicyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isArabic = LocalAppStrings.current.isArabic

    BackHandler(onBack = onBack)

    val sections = remember(isArabic) {
        if (isArabic) {
            listOf(
                PrivacySection(
                    number = 1,
                    title = "جمع المعلومات",
                    paragraphs = listOf(
                        "لا يتطلب تطبيق VIDOX إنشاء حساب أو تسجيل الدخول، ولا نطلب من المستخدم تقديم معلومات شخصية مثل الاسم أو رقم الهاتف أو البريد الإلكتروني لاستخدام الوظائف الأساسية للتطبيق."
                    )
                ),
                PrivacySection(
                    number = 2,
                    title = "الروابط والمحتوى",
                    paragraphs = listOf(
                        "قد يقوم المستخدم بإدخال روابط الفيديوهات والصوت من المنصات المدعومة بهدف معالجتها أو تحميل المحتوى المتاح.",
                        "تُستخدم هذه الروابط لتنفيذ طلب المستخدم فقط، ولا ينبغي اعتبارها معلومات شخصية بحد ذاتها."
                    )
                ),
                PrivacySection(
                    number = 3,
                    title = "الملفات والصلاحيات",
                    paragraphs = listOf(
                        "قد يحتاج التطبيق إلى صلاحيات الوصول إلى الملفات والوسائط من أجل:"
                    ),
                    bullets = listOf(
                        "حفظ الملفات التي يحمّلها المستخدم.",
                        "تشغيل الفيديوهات والمقاطع الصوتية.",
                        "إدارة الملفات المحفوظة داخل التطبيق.",
                        "لا يتم الوصول إلى الملفات إلا بالقدر اللازم لتوفير وظائف التطبيق."
                    )
                ),
                PrivacySection(
                    number = 4,
                    title = "الإعلانات",
                    paragraphs = listOf(
                        "قد يعرض التطبيق إعلانات من خلال خدمات إعلانية تابعة لجهات خارجية مثل Google AdMob.",
                        "قد تستخدم هذه الخدمات معرّفات الإعلانات وبعض المعلومات التقنية لتقديم الإعلانات وقياس أدائها، وفقاً لسياسات الخصوصية الخاصة بها."
                    )
                ),
                PrivacySection(
                    number = 5,
                    title = "خدمات الجهات الخارجية",
                    paragraphs = listOf(
                        "قد يعتمد التطبيق على خدمات خارجية لمعالجة روابط المحتوى وتوفير بعض الوظائف.",
                        "تخضع البيانات التي تتم معالجتها بواسطة تلك الخدمات لسياسات الخصوصية وشروط الاستخدام الخاصة بمقدميها."
                    )
                ),
                PrivacySection(
                    number = 6,
                    title = "حماية البيانات",
                    paragraphs = listOf(
                        "نعمل على اتخاذ تدابير تقنية مناسبة للمساعدة في حماية المعلومات والبيانات من الوصول غير المصرح به أو الاستخدام غير المشروع."
                    )
                ),
                PrivacySection(
                    number = 7,
                    title = "خصوصية الأطفال",
                    paragraphs = listOf(
                        "التطبيق غير موجه للأطفال دون السن المسموح به وفق القوانين المعمول بها، ولا نجمع عن قصد معلومات شخصية من الأطفال."
                    )
                ),
                PrivacySection(
                    number = 8,
                    title = "حقوق الملكية والمحتوى",
                    paragraphs = listOf(
                        "يتحمل المستخدم مسؤولية التأكد من امتلاكه الحق في تحميل أو حفظ أو استخدام أي محتوى يطلب تنزيله، والالتزام بشروط وسياسات المنصات الأصلية وقوانين حقوق الملكية الفكرية."
                    )
                ),
                PrivacySection(
                    number = 9,
                    title = "التعديلات على سياسة الخصوصية",
                    paragraphs = listOf(
                        "قد نقوم بتحديث سياسة الخصوصية من وقت لآخر. سيتم نشر أي تعديلات على هذه الصفحة مع تحديث تاريخ المراجعة."
                    )
                ),
                PrivacySection(
                    number = 10,
                    title = "التواصل معنا",
                    paragraphs = listOf(
                        "إذا كانت لديك أي استفسارات أو أسئلة تتعلق بسياسة الخصوصية، يمكنك التواصل معنا عبر البريد الإلكتروني:"
                    ),
                    showContactEmail = true
                )
            )
        } else {
            listOf(
                PrivacySection(
                    number = 1,
                    title = "Information Collection",
                    paragraphs = listOf(
                        "VIDOX does not require creating an account or signing in, and we do not ask users to provide personal information such as a name, phone number, or email address to use the app's core features."
                    )
                ),
                PrivacySection(
                    number = 2,
                    title = "Links and Content",
                    paragraphs = listOf(
                        "Users may enter video and audio links from supported platforms in order to process them or download available content.",
                        "These links are used solely to fulfill the user's request and should not be considered personal information in themselves."
                    )
                ),
                PrivacySection(
                    number = 3,
                    title = "Files and Permissions",
                    paragraphs = listOf(
                        "The app may require permission to access files and media in order to:"
                    ),
                    bullets = listOf(
                        "Save files downloaded by the user.",
                        "Play videos and audio tracks.",
                        "Manage saved files inside the app.",
                        "Files are accessed only to the extent necessary to provide the app's features."
                    )
                ),
                PrivacySection(
                    number = 4,
                    title = "Advertising",
                    paragraphs = listOf(
                        "The app may display ads through third-party advertising services such as Google AdMob.",
                        "These services may use advertising identifiers and certain technical information to serve ads and measure performance in accordance with their own privacy policies."
                    )
                ),
                PrivacySection(
                    number = 5,
                    title = "Third-Party Services",
                    paragraphs = listOf(
                        "The app may rely on third-party services to process content links and provide certain features.",
                        "Data processed by those services is governed by the privacy policies and terms of use of their respective providers."
                    )
                ),
                PrivacySection(
                    number = 6,
                    title = "Data Protection",
                    paragraphs = listOf(
                        "We take appropriate technical measures to help protect information and data against unauthorized access or unlawful use."
                    )
                ),
                PrivacySection(
                    number = 7,
                    title = "Children's Privacy",
                    paragraphs = listOf(
                        "This app is not directed to children below the applicable legal age, and we do not knowingly collect personal information from children."
                    )
                ),
                PrivacySection(
                    number = 8,
                    title = "Intellectual Property and Content Rights",
                    paragraphs = listOf(
                        "Users are responsible for ensuring they have the right to download, save, or use any content they request to download, and for complying with the terms and policies of original platforms and applicable copyright laws."
                    )
                ),
                PrivacySection(
                    number = 9,
                    title = "Changes to This Privacy Policy",
                    paragraphs = listOf(
                        "We may update this privacy policy from time to time. Any updates will be published on this page with an updated revision date."
                    )
                ),
                PrivacySection(
                    number = 10,
                    title = "Contact Us",
                    paragraphs = listOf(
                        "If you have any questions or inquiries regarding this privacy policy, you can contact us by email at:"
                    ),
                    showContactEmail = true
                )
            )
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
        ) {
            SubScreenTopBar(
                title = if (isArabic) "سياسة الخصوصية – VIDOX" else "Privacy Policy – VIDOX",
                onBack = onBack,
                backTestTag = "privacy_back_button"
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("privacy_policy_list"),
                contentPadding = PaddingValues(
                    horizontal = VidoxTokens.ScreenHorizontal,
                    vertical = VidoxTokens.ScreenVertical
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header / Intro Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VidoxIconBadge(
                                    icon = VidoxIcons.Policy,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                    tint = MaterialTheme.colorScheme.primary,
                                    size = VidoxTokens.IconBadgeBox
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (isArabic) "سياسة الخصوصية – VIDOX" else "Privacy Policy – VIDOX",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (isArabic) VIDOX_PRIVACY_LAST_UPDATED_AR else VIDOX_PRIVACY_LAST_UPDATED_EN,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("privacy_last_updated")
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Text(
                                text = if (isArabic) {
                                    "نحن في VIDOX نحترم خصوصية المستخدمين ونلتزم بحماية بياناتهم. توضح سياسة الخصوصية هذه كيفية تعامل تطبيق VIDOX مع المعلومات والبيانات أثناء استخدام التطبيق."
                                } else {
                                    "At VIDOX, we respect users' privacy and are committed to protecting their data. This privacy policy explains how the VIDOX app handles information and data while you use the app."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // All 10 Numbered Policy Sections
                itemsIndexed(sections) { _, section ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("privacy_section_${section.number}"),
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(
                            VidoxTokens.HairlineBorder,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${section.number}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = "${section.number}. ${section.title}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            section.paragraphs.forEach { para ->
                                Text(
                                    text = para,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            section.bullets.forEach { bullet ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.padding(start = 6.dp)
                                ) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = bullet,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            if (section.showContactEmail) {
                                Surface(
                                    shape = RoundedCornerShape(VidoxTokens.RadiusControl),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = VidoxTokens.MinTouchTarget)
                                        .clip(RoundedCornerShape(VidoxTokens.RadiusControl))
                                        .clickable { launchSupportEmail(context, isArabic) }
                                        .testTag("privacy_contact_email_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = VidoxIcons.Email,
                                            contentDescription = if (isArabic) "إرسال بريد إلكتروني" else "Send email",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(VidoxTokens.IconMd)
                                        )
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            Text(
                                                text = VIDOX_SUPPORT_EMAIL,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Closing banner
                item {
                    Surface(
                        shape = RoundedCornerShape(VidoxTokens.RadiusCard),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isArabic) "VIDOX – خصوصيتك تهمنا." else "VIDOX – Your privacy matters.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("privacy_closing_line")
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun SubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String
) {
    val isArabic = LocalAppStrings.current.isArabic
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(backTestTag)
        ) {
            Icon(
                imageVector = VidoxIcons.Back,
                contentDescription = if (isArabic) "رجوع" else "Back"
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    mono: Boolean = false,
    valueTestTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = if (mono) JetBrainsMonoFontFamily else null,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(valueTestTag)
        )
    }
}

@Composable
private fun AboutActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    subtitleIsLtrMono: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        VidoxIconBadge(
            icon = icon,
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
            tint = MaterialTheme.colorScheme.primary,
            size = VidoxTokens.IconBadgeBox
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitleIsLtrMono) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = subtitle,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = VidoxIcons.ChevronEnd,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(VidoxTokens.IconMd)
        )
    }
}
