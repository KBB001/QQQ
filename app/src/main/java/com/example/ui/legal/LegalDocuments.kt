package com.example.ui.legal

import androidx.compose.runtime.Immutable

enum class LegalDocumentType(val title: String) {
    TERMS_OF_USE("Условия использования"),
    PRIVACY_POLICY("Политика конфиденциальности"),
    PUBLIC_OFFER("Публичная оферта")
}

@Immutable
data class LegalSection(
    val heading: String,
    val body: String
)

@Immutable
data class LegalDocument(
    val type: LegalDocumentType,
    val updatedDate: String,
    val summary: String,
    val sections: List<LegalSection>
)

object LegalDocuments {

    fun get(type: LegalDocumentType): LegalDocument = when (type) {
        LegalDocumentType.TERMS_OF_USE -> termsOfUse
        LegalDocumentType.PRIVACY_POLICY -> privacyPolicy
        LegalDocumentType.PUBLIC_OFFER -> publicOffer
    }

    private val termsOfUse = LegalDocument(
        type = LegalDocumentType.TERMS_OF_USE,
        updatedDate = "Редакция от 26.12.2026",
        summary = "Правила использования мобильного приложения Sonora на Android.",
        sections = listOf(
            LegalSection(
                heading = "1. Назначение приложения",
                body = "Sonora — это клиентский музыкальный проигрыватель для Android с поддержкой потокового воспроизведения, локального кэширования, офлайн-загрузок, эквалайзера и пользовательских плейлистов."
            ),
            LegalSection(
                heading = "2. Учётная запись и внешние сервисы",
                body = "Подключение аккаунта YouTube Music является добровольным и выполняется пользователем через встроенную защищённую страницу входа (HTTPS/TLS 1.2+) или ручной импорт cookies. Приложение не запрашивает и не хранит ваш пароль."
            ),
            LegalSection(
                heading = "3. Допустимое использование",
                body = "Пользователь обязуется использовать приложение в рамках применимого законодательства и правил сторонних медиаплатформ. Все права на аудиоконтент, обложки и тексты песен принадлежат их законным правообладателям."
            ),
            LegalSection(
                heading = "4. Обновления и стабильность",
                body = "Функциональность Sonora предоставляется по принципу «как есть» (as is). Интерфейс, поддерживаемые форматы и способы синхронизации могут обновляться для повышения безопасности и производительности."
            )
        )
    )

    private val privacyPolicy = LegalDocument(
        type = LegalDocumentType.PRIVACY_POLICY,
        updatedDate = "Редакция от 26.12.2026",
        summary = "Какие данные сохраняются на вашем устройстве и как вы ими управляете.",
        sections = listOf(
            LegalSection(
                heading = "1. Хранение данных на устройстве",
                body = "Избранные треки, плейлисты, история прослушивания, поисковые запросы, профиль музыкальных вкусов и настройки плеера сохраняются локально на вашем устройстве. База данных защищена локальным шифрованием AES-256."
            ),
            LegalSection(
                heading = "2. Cookies и веб-сессии",
                body = "Sonora не использует встроенные рекламные трекеры. Технические cookies применяются только при явном входе в YouTube Music для авторизации и синхронизации вашей медиатеки. Выбор согласия на cookies сохраняется локально и может быть изменён в разделе «Настройки»."
            ),
            LegalSection(
                heading = "3. Сетевая безопасность",
                body = "Сетевые запросы выполняются исключительно по защищённому протоколу HTTPS (TLS 1.2+). Небезопасные HTTP-переходы автоматически блокируются. Резервные копии по умолчанию шифруются с паролем пользователя (AES-256-GCM)."
            ),
            LegalSection(
                heading = "4. Управление и удаление данных",
                body = "Вы можете в любой момент удалить историю, временный кэш, сессии аккаунта YouTube Music, cookies и профиль вкусов через раздел «Настройки → Безопасность и защита»."
            )
        )
    )

    private val publicOffer = LegalDocument(
        type = LegalDocumentType.PUBLIC_OFFER,
        updatedDate = "Редакция от 26.12.2026",
        summary = "Условия предоставления доступа к приложению Sonora.",
        sections = listOf(
            LegalSection(
                heading = "1. Общие положения",
                body = "Настоящая публичная оферта определяет условия безвозмездного использования мобильного приложения Sonora для личного некоммерческого прослушивания музыки."
            ),
            LegalSection(
                heading = "2. Акцепт оферты",
                body = "Установка отметки согласия с Условиями использования, Политикой конфиденциальности и Публичной офертой и нажатие кнопки «Продолжить» подтверждают полное принятие настоящих условий."
            ),
            LegalSection(
                heading = "3. Отсутствие скрытых платежей",
                body = "Базовая функциональность приложения предоставляется бесплатно и не оформляет автоматических подписок без явного согласия пользователя."
            ),
            LegalSection(
                heading = "4. Ответственность и отзыв согласия",
                body = "Пользователь самостоятельно отвечает за сохранность паролей к своим зашифрованным резервным копиям и безопасность устройства. Использование приложения можно прекратить в любой момент, очистив локальные данные или удалив приложение."
            )
        )
    )

    val all: List<LegalDocument> = listOf(
        termsOfUse,
        privacyPolicy,
        publicOffer
    )
}
