package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.BuildConfig
import com.example.data.remote.ApiClient
import com.example.data.remote.UploadCompleteRequest
import com.example.data.remote.UploadMediaRequest
import com.example.data.remote.UploadSignatureRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class CountryInfo(
    val code: String,
    val name: String,
    val flag: String,
    val dialCode: String,
    val currencyCode: String,
    val currencySymbol: String,
    val ratePer100Coins: Double,
    val ngnConversionRate: Double,
    val defaultCity: String,
    val defaultState: String,
    val states: List<String>
)

object GlobalCountries {
    val all = listOf(
        CountryInfo(
            code = "NG",
            name = "Nigeria",
            flag = "🇳🇬",
            dialCode = "+234",
            currencyCode = "NGN",
            currencySymbol = "₦",
            ratePer100Coins = 500.0,
            ngnConversionRate = 1.0,
            defaultCity = "Lagos",
            defaultState = "Lagos",
            states = listOf(
                "Abia", "Adamawa", "Akwa Ibom", "Anambra", "Bauchi", "Bayelsa", "Benue",
                "Borno", "Cross River", "Delta", "Ebonyi", "Edo", "Ekiti", "Enugu",
                "FCT Abuja", "Gombe", "Imo", "Jigawa", "Kaduna", "Kano", "Katsina",
                "Kebbi", "Kogi", "Kwara", "Lagos", "Nasarawa", "Niger", "Ogun", "Ondo",
                "Osun", "Oyo", "Plateau", "Rivers", "Sokoto", "Taraba", "Yobe", "Zamfara"
            )
        ),
        CountryInfo(
            code = "GH",
            name = "Ghana",
            flag = "🇬🇭",
            dialCode = "+233",
            currencyCode = "GHS",
            currencySymbol = "GH₵",
            ratePer100Coins = 7.5,
            ngnConversionRate = 0.0095,
            defaultCity = "Accra",
            defaultState = "Greater Accra",
            states = listOf(
                "Ahafo", "Ashanti", "Bono", "Bono East", "Central", "Eastern",
                "Greater Accra", "North East", "Northern", "Oti", "Savannah",
                "Upper East", "Upper West", "Volta", "Western", "Western North"
            )
        ),
        CountryInfo(
            code = "KE",
            name = "Kenya",
            flag = "🇰🇪",
            dialCode = "+254",
            currencyCode = "KES",
            currencySymbol = "KSh",
            ratePer100Coins = 65.0,
            ngnConversionRate = 0.082,
            defaultCity = "Nairobi",
            defaultState = "Nairobi",
            states = listOf(
                "Baringo", "Bomet", "Bungoma", "Busia", "Elgeyo-Marakwet", "Embu", "Garissa",
                "Homa Bay", "Isiolo", "Kajiado", "Kakamega", "Kericho", "Kiambu", "Kilifi",
                "Kirinyaga", "Kisii", "Kisumu", "Kitui", "Kwale", "Laikipia", "Lamu",
                "Machakos", "Makueni", "Mandera", "Marsabit", "Meru", "Migori", "Mombasa",
                "Murang'a", "Nairobi", "Nakuru", "Nandi", "Narok", "Nyamira", "Nyandarua",
                "Nyeri", "Samburu", "Siaya", "Taita-Taveta", "Tana River", "Tharaka-Nithi",
                "Trans Nzoia", "Turkana", "Uasin Gishu", "Vihiga", "Wajir", "West Pokot"
            )
        ),
        CountryInfo(
            code = "US",
            name = "United States",
            flag = "🇺🇸",
            dialCode = "+1",
            currencyCode = "USD",
            currencySymbol = "$",
            ratePer100Coins = 0.50,
            ngnConversionRate = 0.00063,
            defaultCity = "New York",
            defaultState = "New York",
            states = listOf(
                "Alabama", "Alaska", "Arizona", "Arkansas", "California", "Colorado",
                "Connecticut", "Delaware", "District of Columbia", "Florida", "Georgia",
                "Hawaii", "Idaho", "Illinois", "Indiana", "Iowa", "Kansas", "Kentucky",
                "Louisiana", "Maine", "Maryland", "Massachusetts", "Michigan", "Minnesota",
                "Mississippi", "Missouri", "Montana", "Nebraska", "Nevada", "New Hampshire",
                "New Jersey", "New Mexico", "New York", "North Carolina", "North Dakota",
                "Ohio", "Oklahoma", "Oregon", "Pennsylvania", "Rhode Island", "South Carolina",
                "South Dakota", "Tennessee", "Texas", "Utah", "Vermont", "Virginia",
                "Washington", "West Virginia", "Wisconsin", "Wyoming"
            )
        ),
        CountryInfo(
            code = "GB",
            name = "United Kingdom",
            flag = "🇬🇧",
            dialCode = "+44",
            currencyCode = "GBP",
            currencySymbol = "£",
            ratePer100Coins = 0.40,
            ngnConversionRate = 0.00050,
            defaultCity = "London",
            defaultState = "Greater London",
            states = listOf(
                "England", "Scotland", "Wales", "Northern Ireland", "Greater London",
                "Greater Manchester", "West Midlands", "West Yorkshire", "Merseyside",
                "Kent", "Essex", "Hampshire", "Surrey", "Lancashire"
            )
        ),
        CountryInfo(
            code = "IN",
            name = "India",
            flag = "🇮🇳",
            dialCode = "+91",
            currencyCode = "INR",
            currencySymbol = "₹",
            ratePer100Coins = 42.0,
            ngnConversionRate = 0.053,
            defaultCity = "Mumbai",
            defaultState = "Maharashtra",
            states = listOf(
                "Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar", "Chandigarh",
                "Chhattisgarh", "Delhi", "Goa", "Gujarat", "Haryana", "Himachal Pradesh",
                "Jammu and Kashmir", "Jharkhand", "Karnataka", "Kerala", "Madhya Pradesh",
                "Maharashtra", "Manipur", "Meghalaya", "Mizoram", "Nagaland", "Odisha",
                "Punjab", "Rajasthan", "Sikkim", "Tamil Nadu", "Telangana", "Tripura",
                "Uttar Pradesh", "Uttarakhand", "West Bengal"
            )
        ),
        CountryInfo(
            code = "BR",
            name = "Brazil",
            flag = "🇧🇷",
            dialCode = "+55",
            currencyCode = "BRL",
            currencySymbol = "R$",
            ratePer100Coins = 2.80,
            ngnConversionRate = 0.0036,
            defaultCity = "São Paulo",
            defaultState = "São Paulo",
            states = listOf(
                "Acre", "Alagoas", "Amapá", "Amazonas", "Bahia", "Ceará",
                "Distrito Federal", "Espírito Santo", "Goiás", "Maranhão", "Mato Grosso",
                "Mato Grosso do Sul", "Minas Gerais", "Pará", "Paraíba", "Paraná",
                "Pernambuco", "Piauí", "Rio de Janeiro", "Rio Grande do Norte",
                "Rio Grande do Sul", "Rondônia", "Roraima", "Santa Catarina",
                "São Paulo", "Sergipe", "Tocantins"
            )
        ),
        CountryInfo(
            code = "ZA",
            name = "South Africa",
            flag = "🇿🇦",
            dialCode = "+27",
            currencyCode = "ZAR",
            currencySymbol = "R",
            ratePer100Coins = 9.0,
            ngnConversionRate = 0.011,
            defaultCity = "Johannesburg",
            defaultState = "Gauteng",
            states = listOf(
                "Eastern Cape", "Free State", "Gauteng", "KwaZulu-Natal", "Limpopo",
                "Mpumalanga", "North West", "Northern Cape", "Western Cape"
            )
        ),
        CountryInfo(
            code = "FR",
            name = "France",
            flag = "🇫🇷",
            dialCode = "+33",
            currencyCode = "EUR",
            currencySymbol = "€",
            ratePer100Coins = 0.46,
            ngnConversionRate = 0.00058,
            defaultCity = "Paris",
            defaultState = "Île-de-France",
            states = listOf(
                "Auvergne-Rhône-Alpes", "Bourgogne-Franche-Comté", "Bretagne",
                "Centre-Val de Loire", "Corse", "Grand Est", "Hauts-de-France",
                "Île-de-France", "Normandie", "Nouvelle-Aquitaine", "Occitanie",
                "Pays de la Loire", "Provence-Alpes-Côte d'Azur"
            )
        ),
        CountryInfo(
            code = "DE",
            name = "Germany",
            flag = "🇩🇪",
            dialCode = "+49",
            currencyCode = "EUR",
            currencySymbol = "€",
            ratePer100Coins = 0.46,
            ngnConversionRate = 0.00058,
            defaultCity = "Berlin",
            defaultState = "Berlin",
            states = listOf(
                "Baden-Württemberg", "Bavaria", "Berlin", "Brandenburg", "Bremen",
                "Hamburg", "Hesse", "Lower Saxony", "Mecklenburg-Vorpommern",
                "North Rhine-Westphalia", "Rhineland-Palatinate", "Saarland", "Saxony",
                "Saxony-Anhalt", "Schleswig-Holstein", "Thuringia"
            )
        ),
        CountryInfo(
            code = "ES",
            name = "Spain",
            flag = "🇪🇸",
            dialCode = "+34",
            currencyCode = "EUR",
            currencySymbol = "€",
            ratePer100Coins = 0.46,
            ngnConversionRate = 0.00058,
            defaultCity = "Madrid",
            defaultState = "Community of Madrid",
            states = listOf(
                "Andalusia", "Aragon", "Asturias", "Balearic Islands", "Basque Country",
                "Canary Islands", "Cantabria", "Castile and León", "Castilla-La Mancha",
                "Catalonia", "Community of Madrid", "Extremadura", "Galicia", "La Rioja",
                "Navarre", "Region of Murcia", "Valencian Community"
            )
        ),
        CountryInfo(
            code = "SA",
            name = "Saudi Arabia",
            flag = "🇸🇦",
            dialCode = "+966",
            currencyCode = "SAR",
            currencySymbol = "﷼",
            ratePer100Coins = 1.88,
            ngnConversionRate = 0.0024,
            defaultCity = "Riyadh",
            defaultState = "Riyadh",
            states = listOf(
                "Al Bahah", "Al Jouf", "Asir", "Eastern Province", "Hail", "Jazan",
                "Madinah", "Makkah", "Najran", "Northern Borders", "Qassim",
                "Riyadh", "Tabuk"
            )
        ),
        CountryInfo(
            code = "TZ",
            name = "Tanzania",
            flag = "🇹🇿",
            dialCode = "+255",
            currencyCode = "TZS",
            currencySymbol = "TSh",
            ratePer100Coins = 1300.0,
            ngnConversionRate = 1.65,
            defaultCity = "Dar es Salaam",
            defaultState = "Dar es Salaam",
            states = listOf(
                "Arusha", "Dar es Salaam", "Dodoma", "Geita", "Iringa", "Kagera",
                "Katavi", "Kigoma", "Kilimanjaro", "Lindi", "Manyara", "Mara", "Mbeya",
                "Morogoro", "Mtwara", "Mwanza", "Njombe", "Pemba North", "Pemba South",
                "Pwani", "Rukwa", "Ruvuma", "Shinyanga", "Simiyu", "Singida", "Songwe",
                "Tabora", "Tanga", "Zanzibar Central/South", "Zanzibar North",
                "Zanzibar Urban/West"
            )
        ),
        CountryInfo(
            code = "CA",
            name = "Canada",
            flag = "🇨🇦",
            dialCode = "+1",
            currencyCode = "CAD",
            currencySymbol = "C$",
            ratePer100Coins = 0.68,
            ngnConversionRate = 0.00086,
            defaultCity = "Toronto",
            defaultState = "Ontario",
            states = listOf(
                "Alberta", "British Columbia", "Manitoba", "New Brunswick",
                "Newfoundland and Labrador", "Northwest Territories", "Nova Scotia",
                "Nunavut", "Ontario", "Prince Edward Island", "Quebec", "Saskatchewan",
                "Yukon"
            )
        ),
        CountryInfo(
            code = "NE",
            name = "Niger",
            flag = "🇳🇪",
            dialCode = "+227",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Niamey",
            defaultState = "Niamey",
            states = listOf("Agadez", "Diffa", "Dosso", "Maradi", "Niamey", "Tahoua", "Tillabéri", "Zinder")
        ),
        CountryInfo(
            code = "CM",
            name = "Cameroon",
            flag = "🇨🇲",
            dialCode = "+237",
            currencyCode = "XAF",
            currencySymbol = "FCFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Douala",
            defaultState = "Littoral",
            states = listOf("Adamawa", "Centre", "East", "Far North", "Littoral", "North", "Northwest", "South", "Southwest", "West")
        ),
        CountryInfo(
            code = "SN",
            name = "Senegal",
            flag = "🇸🇳",
            dialCode = "+221",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Dakar",
            defaultState = "Dakar",
            states = listOf("Dakar", "Diourbel", "Fatick", "Kaffrine", "Kaolack", "Kédougou", "Kolda", "Louga", "Matam", "Saint-Louis", "Sédhiou", "Tambacounda", "Thiès", "Ziguinchor")
        ),
        CountryInfo(
            code = "CI",
            name = "Côte d'Ivoire",
            flag = "🇨🇮",
            dialCode = "+225",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Abidjan",
            defaultState = "Abidjan",
            states = listOf("Abidjan", "Bas-Sassandra", "Comoé", "Denguélé", "Gôh-Djiboua", "Lacs", "Lagunes", "Montagnes", "Sassandra-Marahoué", "Savanes", "Vallée du Bandama", "Woroba", "Yamoussoukro", "Zanzan")
        ),
        CountryInfo(
            code = "BJ",
            name = "Benin",
            flag = "🇧🇯",
            dialCode = "+229",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Cotonou",
            defaultState = "Littoral",
            states = listOf("Alibori", "Atakora", "Atlantique", "Borgou", "Collines", "Donga", "Kouffo", "Littoral", "Mono", "Ouémé", "Plateau", "Zou")
        ),
        CountryInfo(
            code = "TD",
            name = "Chad",
            flag = "🇹🇩",
            dialCode = "+235",
            currencyCode = "XAF",
            currencySymbol = "FCFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "N'Djamena",
            defaultState = "N'Djamena",
            states = listOf("Batha", "Borkou", "Chari-Baguirmi", "Ennedi", "Guéra", "Hadjer-Lamis", "Kanem", "Lac", "Logone Occidental", "Logone Oriental", "Mandoul", "Mayo-Kebbi", "Moyen-Chari", "N'Djamena", "Ouaddaï", "Salamat", "Sila", "Tandjilé", "Tibesti", "Wadi Fira")
        ),
        CountryInfo(
            code = "ML",
            name = "Mali",
            flag = "🇲🇱",
            dialCode = "+223",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Bamako",
            defaultState = "Bamako",
            states = listOf("Bamako", "Gao", "Kayes", "Kidal", "Koulikoro", "Mopti", "Ségou", "Sikasso", "Tombouctou")
        ),
        CountryInfo(
            code = "TG",
            name = "Togo",
            flag = "🇹🇬",
            dialCode = "+228",
            currencyCode = "XOF",
            currencySymbol = "CFA",
            ratePer100Coins = 300.0,
            ngnConversionRate = 0.38,
            defaultCity = "Lomé",
            defaultState = "Maritime",
            states = listOf("Centrale", "Kara", "Maritime", "Plateaux", "Savanes")
        ),
        CountryInfo(
            code = "EG",
            name = "Egypt",
            flag = "🇪🇬",
            dialCode = "+20",
            currencyCode = "EGP",
            currencySymbol = "E£",
            ratePer100Coins = 24.5,
            ngnConversionRate = 0.031,
            defaultCity = "Cairo",
            defaultState = "Cairo",
            states = listOf("Alexandria", "Aswan", "Asyut", "Beheira", "Beni Suef", "Cairo", "Dakahlia", "Damietta", "Faiyum", "Gharbia", "Giza", "Ismailia", "Kafr El Sheikh", "Luxor", "Matruh", "Minya", "Monufia", "New Valley", "North Sinai", "Port Said", "Qalyubia", "Qena", "Red Sea", "Sharqia", "Sohag", "South Sinai", "Suez")
        ),
        CountryInfo(
            code = "MA",
            name = "Morocco",
            flag = "🇲🇦",
            dialCode = "+212",
            currencyCode = "MAD",
            currencySymbol = "MAD",
            ratePer100Coins = 5.0,
            ngnConversionRate = 0.0063,
            defaultCity = "Casablanca",
            defaultState = "Casablanca-Settat",
            states = listOf("Béni Mellal-Khénifra", "Casablanca-Settat", "Drâa-Tafilalet", "Fès-Meknès", "Guelmim-Oued Noun", "Laâyoune-Sakia El Hamra", "Marrakesh-Safi", "Oriental", "Rabat-Salé-Kénitra", "Souss-Massa", "Tanger-Tétouan-Al Hoceïma")
        ),
        CountryInfo(
            code = "ET",
            name = "Ethiopia",
            flag = "🇪🇹",
            dialCode = "+251",
            currencyCode = "ETB",
            currencySymbol = "Br",
            ratePer100Coins = 60.0,
            ngnConversionRate = 0.076,
            defaultCity = "Addis Ababa",
            defaultState = "Addis Ababa",
            states = listOf("Addis Ababa", "Afar", "Amhara", "Benishangul-Gumuz", "Dire Dawa", "Gambela", "Harari", "Oromia", "Sidama", "Somali", "South Ethiopia", "Tigray")
        ),
        CountryInfo(
            code = "UG",
            name = "Uganda",
            flag = "🇺🇬",
            dialCode = "+256",
            currencyCode = "UGX",
            currencySymbol = "USh",
            ratePer100Coins = 1850.0,
            ngnConversionRate = 2.35,
            defaultCity = "Kampala",
            defaultState = "Central",
            states = listOf("Central", "Eastern", "Northern", "Western")
        ),
        CountryInfo(
            code = "RW",
            name = "Rwanda",
            flag = "🇷🇼",
            dialCode = "+250",
            currencyCode = "RWF",
            currencySymbol = "FRw",
            ratePer100Coins = 680.0,
            ngnConversionRate = 0.86,
            defaultCity = "Kigali",
            defaultState = "Kigali",
            states = listOf("Eastern", "Kigali", "Northern", "Southern", "Western")
        ),
        CountryInfo(
            code = "AE",
            name = "United Arab Emirates",
            flag = "🇦🇪",
            dialCode = "+971",
            currencyCode = "AED",
            currencySymbol = "AED",
            ratePer100Coins = 1.84,
            ngnConversionRate = 0.0023,
            defaultCity = "Dubai",
            defaultState = "Dubai",
            states = listOf("Abu Dhabi", "Ajman", "Dubai", "Fujairah", "Ras Al Khaimah", "Sharjah", "Umm Al Quwain")
        ),
        CountryInfo(
            code = "PK",
            name = "Pakistan",
            flag = "🇵🇰",
            dialCode = "+92",
            currencyCode = "PKR",
            currencySymbol = "₨",
            ratePer100Coins = 140.0,
            ngnConversionRate = 0.18,
            defaultCity = "Karachi",
            defaultState = "Sindh",
            states = listOf("Azad Kashmir", "Balochistan", "Gilgit-Baltistan", "Islamabad", "Khyber Pakhtunkhwa", "Punjab", "Sindh")
        ),
        CountryInfo(
            code = "ID",
            name = "Indonesia",
            flag = "🇮🇩",
            dialCode = "+62",
            currencyCode = "IDR",
            currencySymbol = "Rp",
            ratePer100Coins = 7900.0,
            ngnConversionRate = 10.0,
            defaultCity = "Jakarta",
            defaultState = "Jakarta",
            states = listOf("Bali", "Banten", "Central Java", "East Java", "Jakarta", "North Sumatra", "South Sulawesi", "West Java", "Yogyakarta")
        ),
        CountryInfo(
            code = "TR",
            name = "Turkey",
            flag = "🇹🇷",
            dialCode = "+90",
            currencyCode = "TRY",
            currencySymbol = "₺",
            ratePer100Coins = 17.5,
            ngnConversionRate = 0.022,
            defaultCity = "Istanbul",
            defaultState = "Istanbul",
            states = listOf("Ankara", "Antalya", "Bursa", "Gaziantep", "Istanbul", "İzmir", "Konya")
        ),
        CountryInfo(
            code = "AU",
            name = "Australia",
            flag = "🇦🇺",
            dialCode = "+61",
            currencyCode = "AUD",
            currencySymbol = "A$",
            ratePer100Coins = 0.77,
            ngnConversionRate = 0.00097,
            defaultCity = "Sydney",
            defaultState = "New South Wales",
            states = listOf("Australian Capital Territory", "New South Wales", "Northern Territory", "Queensland", "South Australia", "Tasmania", "Victoria", "Western Australia")
        )
    )

    fun byCode(code: String?): CountryInfo =
        all.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: all.first { it.code == "US" }

    fun statesFor(code: String?): List<String> = byCode(code).states

    fun detectDeviceCountry(): CountryInfo {
        val deviceCode = Locale.getDefault().country
        return all.firstOrNull { it.code.equals(deviceCode, ignoreCase = true) }
            ?: all.first { it.code == "US" }
    }

    fun isAtLeast13YearsOld(dobInput: String): Boolean {
        val clean = dobInput.trim()
        if (!clean.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) return false
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val date = fmt.parse(clean) ?: return false
            val dobCal = Calendar.getInstance().apply { time = date }
            val cutoff = Calendar.getInstance().apply { add(Calendar.YEAR, -13) }
            !dobCal.after(cutoff)
        } catch (_: Exception) {
            false
        }
    }
}

object GlobalLanguages {
    val supported = listOf(
        "en" to "English",
        "ha" to "Hausa",
        "pcm" to "Pidgin",
        "fr" to "Français",
        "ar" to "العربية",
        "es" to "Español",
        "pt" to "Português",
        "hi" to "हिन्दी",
        "sw" to "Kiswahili"
    )

    fun detectDeviceLanguage(): String {
        val code = Locale.getDefault().language.lowercase(Locale.ROOT)
        return supported.firstOrNull { it.first == code }?.first ?: "en"
    }

    fun labelFor(code: String): String =
        supported.firstOrNull { it.first == code }?.second ?: "English"
}

object GlobalFormatters {
    fun formatRelativeTime(timestampMillis: Long?): String {
        if (timestampMillis == null || timestampMillis <= 0L) return "Just now"
        val date = Date(timestampMillis)
        val now = System.currentTimeMillis()
        val diffMs = (now - date.time).coerceAtLeast(0L)
        val mins = TimeUnit.MILLISECONDS.toMinutes(diffMs)
        val hours = TimeUnit.MILLISECONDS.toHours(diffMs)
        val days = TimeUnit.MILLISECONDS.toDays(diffMs)

        return when {
            mins < 1 -> "Just now"
            mins < 60 -> "$mins min${if (mins == 1L) "" else "s"} ago"
            hours < 24 -> "$hours hr${if (hours == 1L) "" else "s"} ago"
            days == 1L -> {
                val calNow = Calendar.getInstance(TimeZone.getDefault())
                val calThen = Calendar.getInstance(TimeZone.getDefault()).apply { time = date }
                if (calNow.get(Calendar.DAY_OF_YEAR) - calThen.get(Calendar.DAY_OF_YEAR) <= 1) "Yesterday"
                else SimpleDateFormat("MMM d", Locale.getDefault()).apply { timeZone = TimeZone.getDefault() }.format(date)
            }
            days < 7 -> "$days days ago"
            else -> SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).apply { timeZone = TimeZone.getDefault() }.format(date)
        }
    }

    fun formatCoinsValue(coins: Long, country: CountryInfo): String {
        val value = (coins / 100.0) * country.ratePer100Coins
        return if (value >= 100.0) {
            "${country.currencySymbol}${String.format(Locale.US, "%,.0f", value)} (${country.currencyCode})"
        } else {
            "${country.currencySymbol}${String.format(Locale.US, "%.2f", value)} (${country.currencyCode})"
        }
    }

    fun formatNgnInLocalCurrency(amountNgn: Long, country: CountryInfo): String {
        if (country.code == "NG") {
            return "₦${String.format(Locale.US, "%,d", amountNgn)}"
        }
        val converted = amountNgn * country.ngnConversionRate
        return if (converted >= 100.0) {
            "${country.currencySymbol}${String.format(Locale.US, "%,.0f", converted)}"
        } else {
            "${country.currencySymbol}${String.format(Locale.US, "%.2f", converted)}"
        }
    }
}

object CloudinaryUploader {
    private val ALLOWED_IMAGE_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif"
    )
    private val ALLOWED_VIDEO_MIME_TYPES = setOf("video/mp4", "video/quicktime", "video/webm", "video/3gpp")
    private val ALLOWED_AUDIO_MIME_TYPES = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/aac",
        "audio/ogg",
        "audio/wav",
        "audio/x-wav",
        "audio/3gpp",
        "audio/webm"
    )
    private val FORBIDDEN_EXTENSION_REGEX = Regex(
        "\\.(exe|js|mjs|cjs|html|htm|svg|php|py|rb|sh|bat|cmd|ps1|dll|msi|apk)$",
        RegexOption.IGNORE_CASE
    )
    const val MAX_UPLOAD_IMAGE_BYTES = 5 * 1024 * 1024L
    const val MAX_UPLOAD_VIDEO_BYTES = 50 * 1024 * 1024L
    const val MAX_UPLOAD_AUDIO_BYTES = 20 * 1024 * 1024L

    private fun extractCloudinaryErrorMessage(rawBody: String, code: Int, fallback: String): String {
        val cloudMsg = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty().trim()
        }.getOrDefault("")
        return if (cloudMsg.isNotBlank()) "$fallback: $cloudMsg" else "$fallback ($code)."
    }

    private fun resolveVideoMimeAndExt(context: Context, uri: Uri, fileNameHint: String = ""): Pair<String, String> {
        val name = fileNameHint.ifBlank { resolveUriDisplayName(context, uri) }.lowercase(Locale.ROOT)
        val rawMime = context.contentResolver.getType(uri)?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            rawMime == "video/quicktime" || name.endsWith(".mov") -> "video/quicktime" to "mov"
            rawMime == "video/webm" || name.endsWith(".webm") -> "video/webm" to "webm"
            rawMime == "video/3gpp" || name.endsWith(".3gp") -> "video/3gpp" to "3gp"
            else -> "video/mp4" to "mp4"
        }
    }

    private fun resolveAudioMimeAndExt(context: Context, uri: Uri, fileNameHint: String = ""): Pair<String, String> {
        val name = fileNameHint.ifBlank { resolveUriDisplayName(context, uri) }.lowercase(Locale.ROOT)
        val rawMime = context.contentResolver.getType(uri)?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            rawMime == "audio/mpeg" || rawMime == "audio/mp3" || name.endsWith(".mp3") -> "audio/mpeg" to "mp3"
            rawMime == "audio/aac" || name.endsWith(".aac") -> "audio/aac" to "aac"
            rawMime == "audio/ogg" || name.endsWith(".ogg") -> "audio/ogg" to "ogg"
            rawMime == "audio/wav" || rawMime == "audio/x-wav" || name.endsWith(".wav") -> "audio/wav" to "wav"
            rawMime == "audio/3gpp" || name.endsWith(".3gp") -> "audio/3gpp" to "3gp"
            rawMime == "audio/webm" || name.endsWith(".webm") -> "audio/webm" to "webm"
            else -> "audio/mp4" to "m4a"
        }
    }

    fun isSafeUploadExtensionAndMime(
        fileName: String?,
        mimeType: String?,
        isVideo: Boolean,
        isAudio: Boolean = false
    ): Boolean {
        val cleanName = fileName?.trim().orEmpty()
        if (cleanName.isNotEmpty() && FORBIDDEN_EXTENSION_REGEX.containsMatchIn(cleanName)) {
            return false
        }
        val cleanMime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (cleanMime.isBlank()) return false
        return when {
            isAudio -> cleanMime in ALLOWED_AUDIO_MIME_TYPES
            isVideo -> cleanMime in ALLOWED_VIDEO_MIME_TYPES
            else -> cleanMime in ALLOWED_IMAGE_MIME_TYPES
        }
    }

    private fun resolveUriDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") return File(uri.path ?: "").name
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    suspend fun uploadImage(
        context: Context,
        imageUri: Uri,
        cloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
        uploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        if (cleanCloud.isEmpty() || cleanPreset.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Media upload service is temporarily unavailable.")
            )
        }
        try {
            val rawMime = context.contentResolver.getType(imageUri)?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val mimeType = if (rawMime.isBlank() || rawMime == "application/octet-stream") "image/jpeg" else rawMime
            val fileName = resolveUriDisplayName(context, imageUri)
            if (!isSafeUploadExtensionAndMime(fileName, mimeType, isVideo = false)) {
                return@withContext Result.failure(
                    IllegalStateException("Only JPG, PNG, WebP, or HEIC images are allowed.")
                )
            }
            val rawSize = context.contentResolver.openAssetFileDescriptor(imageUri, "r")?.use { it.length } ?: -1L
            if (rawSize > MAX_UPLOAD_IMAGE_BYTES * 3L) {
                return@withContext Result.failure(
                    IllegalStateException("Selected image is too large. Max 5MB allowed.")
                )
            }

            val bytes = compressImageToWebpMax200Kb(
                context = context,
                uri = imageUri,
                maxWidthPx = EfficiencyPolicy.MAX_UPLOAD_IMAGE_WIDTH_PX,
                maxBytes = EfficiencyPolicy.MAX_UPLOAD_IMAGE_BYTES
            ) ?: return@withContext Result.failure(IllegalStateException("Unable to read or compress selected image"))

            if (bytes.size > MAX_UPLOAD_IMAGE_BYTES) {
                return@withContext Result.failure(IllegalStateException("Image exceeds 5MB upload limit."))
            }

            val randomFileName = "weapp_${java.util.UUID.randomUUID()}.webp"
            val boundary = "----WeAppBoundary${System.currentTimeMillis()}"
            val url = URL("https://api.cloudinary.com/v1_1/$cleanCloud/image/upload")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15000
                readTimeout = 25000
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"upload_preset\"\r\n\r\n")
                out.writeBytes("$cleanPreset\r\n")

                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$randomFileName\"\r\n")
                out.writeBytes("Content-Type: image/webp\r\n\r\n")
                out.write(bytes)
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException(extractCloudinaryErrorMessage(body, code, "Image upload error"))
                )
            }
            val secureUrl = JSONObject(body).optString("secure_url", "")
            if (secureUrl.isBlank() || !secureUrl.startsWith("https://")) {
                Result.failure(IllegalStateException("Upload service did not return a valid media URL."))
            } else {
                Result.success(CloudinaryUrlOptimizer.optimizeImageUrl(secureUrl, ImageQualityMode.HIGH))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadVideo(
        context: Context,
        videoUri: Uri,
        cloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
        uploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET,
        onProgress: (Float) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        if (cleanCloud.isEmpty() || cleanPreset.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Video upload service is temporarily unavailable.")
            )
        }
        var tempCopy: File? = null
        try {
            val fileName = resolveUriDisplayName(context, videoUri)
            val (mimeType, ext) = resolveVideoMimeAndExt(context, videoUri, fileName)
            if (!isSafeUploadExtensionAndMime(fileName, mimeType, isVideo = true)) {
                return@withContext Result.failure(
                    IllegalStateException("Only MP4, MOV, WebM, or 3GP video files are allowed.")
                )
            }

            var resolvedUri = videoUri
            var totalBytes: Long = if (videoUri.scheme == "file") {
                File(videoUri.path ?: "").length()
            } else {
                context.contentResolver.openAssetFileDescriptor(videoUri, "r")?.use { it.length } ?: -1L
            }
            if (totalBytes > MAX_UPLOAD_VIDEO_BYTES) {
                return@withContext Result.failure(IllegalStateException("Video exceeds 50MB maximum allowed size."))
            }
            if (totalBytes <= 0L && videoUri.scheme != "file") {
                tempCopy = copyUriToTempFile(context, videoUri, ".$ext", MAX_UPLOAD_VIDEO_BYTES)
                if (tempCopy != null && tempCopy.length() > 0L) {
                    resolvedUri = Uri.fromFile(tempCopy)
                    totalBytes = tempCopy.length()
                }
            }

            val randomVideoName = "weapp_video_${java.util.UUID.randomUUID()}.$ext"
            val streamingBody = object : RequestBody() {
                override fun contentType() = mimeType.toMediaTypeOrNull()
                override fun contentLength(): Long = totalBytes
                override fun writeTo(sink: BufferedSink) {
                    val input = if (resolvedUri.scheme == "file") {
                        File(resolvedUri.path ?: "").inputStream()
                    } else {
                        context.contentResolver.openInputStream(resolvedUri)
                            ?: throw IllegalStateException("Unable to read selected video")
                    }
                    input.use { stream ->
                        val buffer = ByteArray(32 * 1024)
                        var uploaded = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (totalBytes > 0L) {
                                onProgress((uploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f))
                            }
                        }
                    }
                }
            }

            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("upload_preset", cleanPreset)
                .addFormDataPart("resource_type", "video")
                .addFormDataPart("file", randomVideoName, streamingBody)
                .build()

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(180, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url("https://api.cloudinary.com/v1_1/$cleanCloud/video/upload")
                .post(requestBody)
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException(extractCloudinaryErrorMessage(body, response.code, "Video upload error"))
                    )
                }
                val secureUrl = JSONObject(body).optString("secure_url", "")
                if (secureUrl.isBlank() || !secureUrl.startsWith("https://")) {
                    Result.failure(IllegalStateException("Upload service did not return a valid video URL."))
                } else {
                    onProgress(1f)
                    Result.success(secureUrl)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tempCopy?.delete()
        }
    }

    private fun progressByteArrayRequestBody(
        mimeType: String,
        bytes: ByteArray,
        onProgress: (Float) -> Unit
    ): RequestBody = object : RequestBody() {
        override fun contentType() = mimeType.toMediaTypeOrNull()
        override fun contentLength() = bytes.size.toLong()
        override fun writeTo(sink: BufferedSink) {
            val total = bytes.size.coerceAtLeast(1)
            val chunkSize = 16 * 1024
            var offset = 0
            while (offset < bytes.size) {
                val count = minOf(chunkSize, bytes.size - offset)
                sink.write(bytes, offset, count)
                offset += count
                onProgress((offset.toFloat() / total.toFloat()).coerceIn(0.05f, 0.99f))
            }
        }
    }

    private suspend fun uploadSignedBytes(
        uploadType: String,
        resourceType: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        durationSec: Int = 0,
        onProgress: (Float) -> Unit = {}
    ): Result<String> {
        return try {
            val sig = ApiClient.service().requestUploadSignature(
                UploadSignatureRequest(
                    type = uploadType,
                    resourceType = resourceType,
                    sizeBytes = bytes.size.toLong(),
                    durationSec = durationSec
                )
            )
            if (sig.signature.isBlank() || sig.cloud_name.isBlank() || sig.api_key.isBlank() || sig.public_id.isBlank()) {
                return Result.failure(IllegalStateException("Signed upload configuration incomplete."))
            }
            val targetResource = sig.resource_type.ifBlank { resourceType }
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("api_key", sig.api_key)
                .addFormDataPart("timestamp", sig.timestamp.toString())
                .addFormDataPart("signature", sig.signature)
                .addFormDataPart("folder", sig.folder)
                .addFormDataPart("public_id", sig.public_id)
                .addFormDataPart(
                    "file",
                    fileName,
                    progressByteArrayRequestBody(mimeType, bytes, onProgress)
                )
                .build()

            val client = OkHttpClient.Builder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .build()

            val req = Request.Builder()
                .url("https://api.cloudinary.com/v1_1/${sig.cloud_name}/$targetResource/upload")
                .post(requestBody)
                .build()

            client.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(extractCloudinaryErrorMessage(rawBody, resp.code, "Signed upload error"))
                    )
                }
                val json = JSONObject(rawBody)
                val secureUrl = json.optString("secure_url", "")
                val fullPublicId = json.optString("public_id", "${sig.folder}/${sig.public_id}")
                if (!secureUrl.startsWith("https://")) {
                    return Result.failure(IllegalStateException("Upload service did not return a valid media URL."))
                }
                runCatching {
                    ApiClient.service().completeSignedUpload(
                        UploadCompleteRequest(
                            public_id = fullPublicId,
                            file_url = secureUrl,
                            mimeType = mimeType,
                            sizeBytes = bytes.size.toLong(),
                            durationSec = durationSec
                        )
                    )
                }
                onProgress(1f)
                Result.success(secureUrl)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun copyUriToTempFile(
        context: Context,
        uri: Uri,
        suffix: String,
        maxBytes: Long
    ): File? {
        return runCatching {
            val outFile = File(context.cacheDir, "weapp_tmp_${java.util.UUID.randomUUID()}$suffix")
            val input = context.contentResolver.openInputStream(uri) ?: return null
            var total = 0L
            input.use { src ->
                outFile.outputStream().use { dst ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = src.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            outFile.delete()
                            throw IllegalStateException("Selected video exceeds the maximum allowed size.")
                        }
                        dst.write(buf, 0, read)
                    }
                }
            }
            if (total <= 0L) {
                outFile.delete()
                null
            } else {
                outFile
            }
        }.getOrNull()
    }

    private suspend fun uploadSignedStreamingVideo(
        context: Context,
        videoUri: Uri,
        totalBytes: Long,
        uploadType: String = "reel",
        durationSec: Int = 0,
        onProgress: (Float) -> Unit = {}
    ): Result<String> {
        var tempCopy: File? = null
        return try {
            var resolvedUri = videoUri
            var knownBytes = totalBytes
            val (mimeType, ext) = resolveVideoMimeAndExt(context, videoUri)
            if (knownBytes > MAX_UPLOAD_VIDEO_BYTES) {
                return Result.failure(IllegalStateException("Video exceeds 50MB maximum allowed size."))
            }
            if (knownBytes <= 0L && videoUri.scheme != "file") {
                tempCopy = copyUriToTempFile(context, videoUri, ".$ext", MAX_UPLOAD_VIDEO_BYTES)
                if (tempCopy != null && tempCopy.length() > 0L) {
                    resolvedUri = Uri.fromFile(tempCopy)
                    knownBytes = tempCopy.length()
                }
            }
            val sig = ApiClient.service().requestUploadSignature(
                UploadSignatureRequest(
                    type = uploadType,
                    resourceType = "video",
                    sizeBytes = knownBytes.coerceAtLeast(0L),
                    durationSec = durationSec
                )
            )
            if (sig.signature.isBlank() || sig.cloud_name.isBlank() || sig.api_key.isBlank() || sig.public_id.isBlank()) {
                return Result.failure(IllegalStateException("Signed upload configuration incomplete."))
            }
            val randomVideoName = "weapp_${uploadType}_${java.util.UUID.randomUUID()}.$ext"
            val streamingBody = object : RequestBody() {
                override fun contentType() = mimeType.toMediaTypeOrNull()
                override fun contentLength(): Long = knownBytes
                override fun writeTo(sink: BufferedSink) {
                    val input = if (resolvedUri.scheme == "file") {
                        File(resolvedUri.path ?: "").inputStream()
                    } else {
                        context.contentResolver.openInputStream(resolvedUri)
                            ?: throw IllegalStateException("Unable to read selected video")
                    }
                    input.use { stream ->
                        val buffer = ByteArray(32 * 1024)
                        var uploaded = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (knownBytes > 0L) {
                                onProgress((uploaded.toFloat() / knownBytes.toFloat()).coerceIn(0f, 0.99f))
                            }
                        }
                    }
                }
            }
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("api_key", sig.api_key)
                .addFormDataPart("timestamp", sig.timestamp.toString())
                .addFormDataPart("signature", sig.signature)
                .addFormDataPart("folder", sig.folder)
                .addFormDataPart("public_id", sig.public_id)
                .addFormDataPart("file", randomVideoName, streamingBody)
                .build()

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(180, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build()

            val req = Request.Builder()
                .url("https://api.cloudinary.com/v1_1/${sig.cloud_name}/video/upload")
                .post(requestBody)
                .build()

            client.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(
                        IllegalStateException(extractCloudinaryErrorMessage(rawBody, resp.code, "Video upload error"))
                    )
                }
                val json = JSONObject(rawBody)
                val secureUrl = json.optString("secure_url", "")
                val fullPublicId = json.optString("public_id", "${sig.folder}/${sig.public_id}")
                if (!secureUrl.startsWith("https://")) {
                    return Result.failure(IllegalStateException("Upload service did not return a valid video URL."))
                }
                runCatching {
                    ApiClient.service().completeSignedUpload(
                        UploadCompleteRequest(
                            public_id = fullPublicId,
                            file_url = secureUrl,
                            mimeType = mimeType,
                            sizeBytes = knownBytes.coerceAtLeast(0L),
                            durationSec = durationSec
                        )
                    )
                }
                onProgress(1f)
                Result.success(secureUrl)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tempCopy?.delete()
        }
    }

    suspend fun uploadImageWithBackendFallback(
        context: Context,
        imageUri: Uri,
        cloudName: String,
        uploadPreset: String,
        uploadType: String = "post"
    ): Result<String> = withContext(Dispatchers.IO) {
        val compressedBytes = compressImageToWebpMax200Kb(
            context = context,
            uri = imageUri,
            maxWidthPx = EfficiencyPolicy.MAX_UPLOAD_IMAGE_WIDTH_PX,
            maxBytes = EfficiencyPolicy.MAX_UPLOAD_IMAGE_BYTES
        ) ?: return@withContext Result.failure(
            IllegalStateException("Unable to process selected image. Choose a JPG, PNG, WebP, or HEIC image.")
        )

        var lastError: Throwable? = null
        if (compressedBytes.isNotEmpty() && compressedBytes.size <= MAX_UPLOAD_IMAGE_BYTES) {
            val signedRes = uploadSignedBytes(
                uploadType = uploadType,
                resourceType = "image",
                fileName = "weapp_${java.util.UUID.randomUUID()}.webp",
                mimeType = "image/webp",
                bytes = compressedBytes
            )
            if (signedRes.isSuccess) {
                return@withContext Result.success(
                    CloudinaryUrlOptimizer.optimizeImageUrl(signedRes.getOrThrow(), ImageQualityMode.HIGH)
                )
            }
            lastError = signedRes.exceptionOrNull()
        }

        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        if (cleanCloud.isNotBlank() && cleanPreset.isNotBlank()) {
            val cloudResult = uploadImage(context, imageUri, cleanCloud, cleanPreset)
            if (cloudResult.isSuccess) return@withContext cloudResult
            lastError = cloudResult.exceptionOrNull() ?: lastError
        }

        val base64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
        val fileName = "weapp_${java.util.UUID.randomUUID()}.webp"
        try {
            val res = ApiClient.service().uploadMedia(
                UploadMediaRequest(
                    fileName = fileName,
                    mimeType = "image/webp",
                    base64Data = base64
                )
            )
            if (res.secureUrl.startsWith("https://")) {
                Result.success(CloudinaryUrlOptimizer.optimizeImageUrl(res.secureUrl, ImageQualityMode.HIGH))
            } else {
                Result.failure(IllegalStateException("Upload service did not return a valid media URL."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cause = lastError ?: e
            Result.failure(IllegalStateException(ApiClient.parseErrorMessage(e, cause.message ?: "Image upload failed. Please try again."), e))
        }
    }

    suspend fun uploadVideoWithBackendFallback(
        context: Context,
        videoUri: Uri,
        cloudName: String,
        uploadPreset: String,
        onProgress: (Float) -> Unit = {},
        uploadType: String = "reel"
    ): Result<String> = withContext(Dispatchers.IO) {
        val (inferredMime, inferredExt) = resolveVideoMimeAndExt(context, videoUri)
        val fileSize: Long = if (videoUri.scheme == "file") {
            File(videoUri.path ?: "").length()
        } else {
            context.contentResolver.openAssetFileDescriptor(videoUri, "r")?.use { it.length } ?: -1L
        }
        if (fileSize > MAX_UPLOAD_VIDEO_BYTES) {
            return@withContext Result.failure(IllegalStateException("Video exceeds 50MB maximum allowed size."))
        }
        val signedRes = uploadSignedStreamingVideo(
            context = context,
            videoUri = videoUri,
            totalBytes = fileSize,
            uploadType = uploadType,
            onProgress = onProgress
        )
        if (signedRes.isSuccess) return@withContext signedRes

        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        var cloudRes: Result<String>? = null
        if (cleanCloud.isNotBlank() && cleanPreset.isNotBlank()) {
            val attempt = uploadVideo(context, videoUri, cleanCloud, cleanPreset, onProgress)
            if (attempt.isSuccess) return@withContext attempt
            cloudRes = attempt
        }

        // Only attempt JSON base64 upload for clips under 3.8MB (within Express 6MB JSON limit)
        var backendErr: Throwable? = null
        if (fileSize in 1L..3_800_000L) {
            val rawBytes = runCatching {
                if (videoUri.scheme == "file") {
                    File(videoUri.path ?: "").readBytes()
                } else {
                    context.contentResolver.openInputStream(videoUri)?.use { it.readBytes() }
                }
            }.getOrNull()

            if (rawBytes != null && rawBytes.isNotEmpty()) {
                try {
                    val res = ApiClient.service().uploadMedia(
                        UploadMediaRequest(
                            fileName = "weapp_${uploadType}_${java.util.UUID.randomUUID()}.$inferredExt",
                            mimeType = inferredMime,
                            base64Data = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                        )
                    )
                    if (res.secureUrl.startsWith("https://")) {
                        onProgress(1f)
                        return@withContext Result.success(res.secureUrl)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    backendErr = e
                }
            }
        }
        val primaryErr = cloudRes?.exceptionOrNull() ?: signedRes.exceptionOrNull() ?: backendErr
        val msg = if (primaryErr != null) {
            ApiClient.parseErrorMessage(primaryErr, primaryErr.message ?: "Video upload failed.")
        } else {
            "Video upload failed. Check your connection and try again."
        }
        Result.failure(IllegalStateException(msg, primaryErr))
    }

    suspend fun uploadAudioWithBackendFallback(
        context: Context,
        audioUri: Uri,
        fileNameHint: String = "weapp_audio.m4a",
        cloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
        uploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET,
        durationSec: Int = 0,
        onProgress: (Float) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        val resolvedName = resolveUriDisplayName(context, audioUri).ifBlank { fileNameHint }
        val (inferredMime, inferredExt) = resolveAudioMimeAndExt(context, audioUri, resolvedName)
        if (!isSafeUploadExtensionAndMime(resolvedName, inferredMime, isVideo = false, isAudio = true)) {
            return@withContext Result.failure(IllegalStateException("Only MP3, M4A, AAC, OGG, WAV, 3GP, or WebM audio files are allowed."))
        }

        val rawBytes = runCatching {
            if (audioUri.scheme == "file") {
                File(audioUri.path ?: "").readBytes()
            } else {
                context.contentResolver.openInputStream(audioUri)?.use { it.readBytes() }
            }
        }.getOrNull()

        if (rawBytes == null || rawBytes.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Unable to read audio file."))
        }
        if (rawBytes.size.toLong() > MAX_UPLOAD_AUDIO_BYTES) {
            return@withContext Result.failure(IllegalStateException("Audio exceeds 20MB maximum allowed size."))
        }

        val safeFileName = "weapp_voice_${java.util.UUID.randomUUID()}.$inferredExt"

        onProgress(0.08f)

        // Try server-signed Cloudinary upload first
        val signedAudio = uploadSignedBytes(
            uploadType = "voice",
            resourceType = "video",
            fileName = safeFileName,
            mimeType = inferredMime,
            bytes = rawBytes,
            durationSec = durationSec.coerceIn(0, 120),
            onProgress = onProgress
        )
        if (signedAudio.isSuccess) {
            return@withContext signedAudio
        }
        var lastError: Throwable? = signedAudio.exceptionOrNull()

        // Fallback to unsigned Cloudinary video/upload endpoint only if configured
        if (cleanCloud.isNotBlank() && cleanPreset.isNotBlank()) {
            val unsignedRes = runCatching {
                val requestBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("upload_preset", cleanPreset)
                    .addFormDataPart("resource_type", "video")
                    .addFormDataPart(
                        "file",
                        safeFileName,
                        progressByteArrayRequestBody(inferredMime, rawBytes, onProgress)
                    )
                    .build()

                val client = OkHttpClient.Builder()
                    .connectTimeout(25, TimeUnit.SECONDS)
                    .writeTimeout(60, TimeUnit.SECONDS)
                    .readTimeout(45, TimeUnit.SECONDS)
                    .build()

                val req = Request.Builder()
                    .url("https://api.cloudinary.com/v1_1/$cleanCloud/video/upload")
                    .post(requestBody)
                    .build()

                client.newCall(req).execute().use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException(
                            extractCloudinaryErrorMessage(rawBody, resp.code, "Audio upload error")
                        )
                    }
                    val secureUrl = JSONObject(rawBody).optString("secure_url", "")
                    if (!secureUrl.startsWith("https://")) {
                        throw IllegalStateException("Upload service did not return a valid audio URL.")
                    }
                    secureUrl
                }
            }
            if (unsignedRes.isSuccess) {
                onProgress(1f)
                return@withContext unsignedRes
            }
            lastError = unsignedRes.exceptionOrNull() ?: lastError
        }

        // Backend Cloudinary fallback (within Express 6MB JSON limit)
        if (rawBytes.size <= 3_800_000) {
            try {
                onProgress(0.65f)
                val res = ApiClient.service().uploadMedia(
                    UploadMediaRequest(
                        fileName = safeFileName,
                        mimeType = inferredMime,
                        base64Data = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                    )
                )
                if (res.secureUrl.startsWith("https://")) {
                    onProgress(1f)
                    return@withContext Result.success(res.secureUrl)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext Result.failure(
                    IllegalStateException(ApiClient.parseErrorMessage(e, lastError?.message ?: "Audio upload failed."), e)
                )
            }
        }
        val errMsg = if (lastError != null) {
            ApiClient.parseErrorMessage(lastError, lastError.message ?: "Audio upload failed.")
        } else {
            "Audio upload failed. Check your connection and try again."
        }
        Result.failure(IllegalStateException(errMsg, lastError))
    }

    suspend fun uploadDocumentWithBackendFallback(
        context: Context,
        docUri: Uri,
        cloudName: String = BuildConfig.CLOUDINARY_CLOUD_NAME,
        uploadPreset: String = BuildConfig.CLOUDINARY_UPLOAD_PRESET
    ): Result<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        val cleanCloud = cloudName.trim().ifBlank { BuildConfig.CLOUDINARY_CLOUD_NAME }
        val cleanPreset = uploadPreset.trim().ifBlank { BuildConfig.CLOUDINARY_UPLOAD_PRESET }
        val resolvedName = resolveUriDisplayName(context, docUri).ifBlank {
            "weapp_document_${System.currentTimeMillis()}.pdf"
        }
        if (FORBIDDEN_EXTENSION_REGEX.containsMatchIn(resolvedName)) {
            return@withContext Result.failure(IllegalStateException("Unsupported document format."))
        }
        val rawMime = context.contentResolver.getType(docUri)?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val finalMime = when {
            rawMime == "application/pdf" || resolvedName.endsWith(".pdf", true) -> "application/pdf"
            rawMime == "text/plain" || resolvedName.endsWith(".txt", true) -> "text/plain"
            else -> return@withContext Result.failure(IllegalStateException("Only PDF and TXT documents are supported."))
        }
        val rawBytes = runCatching {
            if (docUri.scheme == "file") File(docUri.path ?: "").readBytes()
            else context.contentResolver.openInputStream(docUri)?.use { it.readBytes() }
        }.getOrNull()

        if (rawBytes == null || rawBytes.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Unable to read selected document."))
        }
        if (rawBytes.size > 10 * 1024 * 1024) {
            return@withContext Result.failure(IllegalStateException("Document exceeds 10MB maximum size."))
        }

        val ext = if (finalMime == "application/pdf") "pdf" else "txt"
        val uploadName = "weapp_${java.util.UUID.randomUUID()}.$ext"

        val signedDoc = uploadSignedBytes(
            uploadType = "document",
            resourceType = "raw",
            fileName = uploadName,
            mimeType = finalMime,
            bytes = rawBytes
        )
        if (signedDoc.isSuccess) {
            return@withContext Result.success(Triple(signedDoc.getOrThrow(), resolvedName, finalMime))
        }
        var lastError: Throwable? = signedDoc.exceptionOrNull()

        if (cleanCloud.isNotBlank() && cleanPreset.isNotBlank()) {
            val cloudRes = runCatching {
                val requestBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("upload_preset", cleanPreset)
                    .addFormDataPart("resource_type", "raw")
                    .addFormDataPart(
                        "file",
                        uploadName,
                        RequestBody.create(finalMime.toMediaTypeOrNull(), rawBytes)
                    )
                    .build()
                val client = OkHttpClient.Builder()
                    .connectTimeout(25, TimeUnit.SECONDS)
                    .writeTimeout(60, TimeUnit.SECONDS)
                    .readTimeout(45, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url("https://api.cloudinary.com/v1_1/$cleanCloud/raw/upload")
                    .post(requestBody)
                    .build()
                client.newCall(req).execute().use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException(
                            extractCloudinaryErrorMessage(rawBody, resp.code, "Document upload error")
                        )
                    }
                    val secureUrl = JSONObject(rawBody).optString("secure_url", "")
                    if (!secureUrl.startsWith("https://")) {
                        throw IllegalStateException("Upload service did not return a valid document URL.")
                    }
                    secureUrl
                }
            }
            if (cloudRes.isSuccess) {
                return@withContext Result.success(Triple(cloudRes.getOrThrow(), resolvedName, finalMime))
            }
            lastError = cloudRes.exceptionOrNull() ?: lastError
        }

        if (rawBytes.size <= 3_800_000) {
            try {
                val res = ApiClient.service().uploadMedia(
                    UploadMediaRequest(
                        fileName = uploadName,
                        mimeType = finalMime,
                        base64Data = Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                    )
                )
                if (res.secureUrl.startsWith("https://")) {
                    return@withContext Result.success(Triple(res.secureUrl, resolvedName, finalMime))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext Result.failure(
                    IllegalStateException(ApiClient.parseErrorMessage(e, lastError?.message ?: "Document upload failed."), e)
                )
            }
        }
        val errMsg = if (lastError != null) {
            ApiClient.parseErrorMessage(lastError, lastError.message ?: "Document upload failed.")
        } else {
            "Document upload failed. Please try a smaller PDF or TXT file."
        }
        Result.failure(IllegalStateException(errMsg, lastError))
    }
}
