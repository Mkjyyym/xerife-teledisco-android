package tech.xerife.teledisco.ui.auth

/** A country entry for the dial-code picker in the auth wizard. */
data class CountryEntry(
    val nameAr: String,
    val dialCode: String,
    val iso: String,
)

/** Common dial codes (Arabic-first ordering, then international). */
object CountryCodes {
    val all: List<CountryEntry> = listOf(
        CountryEntry("السعودية", "+966", "SA"),
        CountryEntry("مصر", "+20", "EG"),
        CountryEntry("الإمارات", "+971", "AE"),
        CountryEntry("الكويت", "+965", "KW"),
        CountryEntry("قطر", "+974", "QA"),
        CountryEntry("البحرين", "+973", "BH"),
        CountryEntry("عُمان", "+968", "OM"),
        CountryEntry("الأردن", "+962", "JO"),
        CountryEntry("فلسطين", "+970", "PS"),
        CountryEntry("لبنان", "+961", "LB"),
        CountryEntry("سوريا", "+963", "SY"),
        CountryEntry("العراق", "+964", "IQ"),
        CountryEntry("اليمن", "+967", "YE"),
        CountryEntry("المغرب", "+212", "MA"),
        CountryEntry("الجزائر", "+213", "DZ"),
        CountryEntry("تونس", "+216", "TN"),
        CountryEntry("ليبيا", "+218", "LY"),
        CountryEntry("السودان", "+249", "SD"),
        CountryEntry("موريتانيا", "+222", "MR"),
        CountryEntry("الصومال", "+252", "SO"),
        CountryEntry("جيبوتي", "+253", "DJ"),
        CountryEntry("جزر القمر", "+269", "KM"),
        CountryEntry("تركيا", "+90", "TR"),
        CountryEntry("إيران", "+98", "IR"),
        CountryEntry("باكستان", "+92", "PK"),
        CountryEntry("الهند", "+91", "IN"),
        CountryEntry("إندونيسيا", "+62", "ID"),
        CountryEntry("ماليزيا", "+60", "MY"),
        CountryEntry("بنغلاديش", "+880", "BD"),
        CountryEntry("نيجيريا", "+234", "NG"),
        CountryEntry("بريطانيا", "+44", "GB"),
        CountryEntry("ألمانيا", "+49", "DE"),
        CountryEntry("فرنسا", "+33", "FR"),
        CountryEntry("إسبانيا", "+34", "ES"),
        CountryEntry("إيطاليا", "+39", "IT"),
        CountryEntry("الولايات المتحدة", "+1", "US"),
        CountryEntry("كندا", "+1", "CA"),
        CountryEntry("البرازيل", "+55", "BR"),
        CountryEntry("روسيا", "+7", "RU"),
        CountryEntry("أستراليا", "+61", "AU"),
    )
}
