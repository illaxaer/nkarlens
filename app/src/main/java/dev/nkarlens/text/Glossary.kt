package dev.nkarlens.text

import dev.nkarlens.domain.ArmenianTextFilter
import dev.nkarlens.domain.Language

/**
 * Small, deterministic Armenian -> Russian/English glossary.
 *
 * It is intentionally not a general dictionary. It covers receipt labels, currency/units and
 * common everyday words so that the parser can render protected fields without NMT and the
 * NMT path gets a little help with short, frequent terms.
 */
object Glossary {

    private data class Entry(val hy: String, val ru: String, val en: String)

    private val entries: List<Entry> = listOf(
        // Receipt labels and values
        Entry("Ընդհանուր գումար", "Общая сумма", "Total"),
        Entry("Ընդհանուր", "Общий", "Total"),
        Entry("Ընդամենը", "Всего", "Total"),
        Entry("գումար", "сумма", "amount"),
        Entry("գումարը", "сумма", "amount"),
        Entry("Զեղչ", "Скидка", "Discount"),
        Entry("ԱԱՀ", "НДС", "VAT"),
        Entry("Ամսաթիվ", "Дата", "Date"),
        Entry("Ժամ", "Время", "Time"),
        Entry("Հեռ.", "Тел.", "Phone"),
        Entry("Հեռախոս", "Телефон", "Phone"),
        Entry("համար", "номер", "number"),
        Entry("Խանութ", "Магазин", "Store"),
        Entry("Կանխավճար", "Предоплата", "Prepayment"),
        Entry("Վճարման եղանակ", "Способ оплаты", "Payment method"),
        Entry("Վճարման", "оплаты", "payment"),
        Entry("եղանակ", "способ", "method"),
        Entry("Քանակ", "Количество", "Quantity"),
        Entry("Գին", "Цена", "Price"),
        Entry("Ապրանք", "Товар", "Item"),
        Entry("Հաշիվ", "Счёт", "Bill"),
        Entry("Գործակալ", "Агент", "Agent"),
        Entry("Կրեդիտ քարտ", "Кредитная карта", "Credit card"),
        Entry("Կրեդիտ", "Кредит", "Credit"),
        Entry("քարտ", "карта", "card"),
        Entry("կանխիկ", "наличные", "cash"),
        Entry("փոխանցում", "перевод", "transfer"),
        Entry("վճար", "оплата", "payment"),
        Entry("ստացել", "получено", "received"),
        Entry("մնացորդ", "остаток", "balance"),
        Entry("ծախս", "расход", "expense"),
        Entry("եկամուտ", "доход", "income"),

        // Receipt labels and values (extended from real Armenian fiscal receipts)
        Entry("Հասցե", "Адрес", "Address"),
        Entry("Առաքում", "Доставка", "Delivery"),
        Entry("Դրամարկղ", "Касса", "Cash register"),
        Entry("Գանձապահ", "Кассир", "Cashier"),
        Entry("Կտրոն", "Чек", "Receipt"),
        Entry("Հերթափոխ", "Смена", "Shift"),
        Entry("ՀՎՀՀ", "ИНН", "TIN"),
        Entry("ՖԻՍԿԱԼ ՀԱՄԱՐ", "Фискальный номер", "Fiscal number"),
        Entry("ՀՍԿԻՉ ՆԻՇԵՐԻ ՔԱՆ", "Номер чека", "Check number"),
        Entry("Գնորդ", "Покупатель", "Buyer"),
        Entry("Բաժին", "Отдел", "Department"),
        Entry("Ականխկ", "Предоплата", "Prepayment"),
        Entry("Ականխավճար", "Предоплата", "Prepayment"),
        Entry("դր.", "драм", "dram"),
        Entry("գ", "г", "g"),
        Entry("Ընդանուր գումար", "Общая сумма", "Total amount"),
        Entry("Ընդանուր", "Общий", "Total"),
        Entry("ՀՎՀՅ", "ИНН покупателя", "Buyer TIN"),

        // Receipt labels and food items from real Armenian fiscal receipts (DSC_0001)
        Entry("Կանխվճ", "Предоплата", "Prepayment"),
        Entry("Պելմենի", "Пельмени", "Pelmeni"),
        Entry("Սածուն", "Мацун", "Matsun"),
        Entry("Ձողիկներ", "Золики", "Zoliki"),
        Entry("Խաչապուրի", "Хачапури", "Khachapuri"),
        Entry("Հասցե", "Адрес", "Address"),

        // Currency and units        Entry("դրամ", "драм", "drams"),
        Entry("֏", "драм", "drams"),
        Entry("AMD", "AMD", "AMD"),
        Entry("հատ", "шт.", "pcs"),
        Entry("լ", "л", "L"),
        Entry("կգ", "кг", "kg"),
        Entry("գրամ", "г", "g"),

        // Food and shopping
        Entry("Կաթ", "Молоко", "Milk"),
        Entry("ջուր", "вода", "water"),
        Entry("հաց", "хлеб", "bread"),
        Entry("շաքար", "сахар", "sugar"),
        Entry("աղ", "соль", "salt"),
        Entry("միս", "мясо", "meat"),
        Entry("պանիր", "сыр", "cheese"),
        Entry("ձու", "яйцо", "egg"),
        Entry("բանան", "банан", "banana"),
        Entry("խնձոր", "яблоко", "apple"),
        Entry("նարինջ", "апельсин", "orange"),
        Entry("լոլիկ", "помидор", "tomato"),
        Entry("վարունգ", "огурец", "cucumber"),
        Entry("կարտոֆիլ", "картофель", "potato"),
        Entry("սուրճ", "кофе", "coffee"),
        Entry("թեյ", "чай", "tea"),
        Entry("հյութ", "сок", "juice"),
        Entry("գարեջուր", "пиво", "beer"),
        Entry("գինի", "вино", "wine"),

        // Everyday words and signs
        Entry("շնորհակալություն", "спасибо", "thank you"),
        Entry("բարեւ", "привет", "hello"),
        Entry("ողջույն", "привет", "hello"),
        Entry("ցտեսություն", "до свидания", "goodbye"),
        Entry("այո", "да", "yes"),
        Entry("ոչ", "нет", "no"),
        Entry("տաք", "горячий", "hot"),
        Entry("սառը", "холодный", "cold"),
        Entry("մեծ", "большой", "big"),
        Entry("փոքր", "маленький", "small"),
        Entry("աջ", "направо", "right"),
        Entry("ձախ", "налево", "left"),
        Entry("ուղիղ", "прямо", "straight"),
        Entry("մուտք", "Приход", "Incoming"),
        Entry("ելք", "Расход", "Outgoing"),
        Entry("բաց", "открыто", "open"),
        Entry("փակ", "закрыто", "closed"),
        Entry("զուգարան", "туалет", "toilet"),
        Entry("օգնություն", "помощь", "help"),
        Entry("վտանգ", "опасность", "danger"),
        Entry("բժիշկ", "врач", "doctor"),
        Entry("ոստիկանություն", "полиция", "police"),
        Entry("հիվանդանոց", "больница", "hospital"),
        Entry("դեղատուն", "аптека", "pharmacy"),
        Entry("ռեստորան", "ресторан", "restaurant"),
        Entry("սրճարան", "кафе", "cafe"),
        Entry("հյուրանոց", "гостиница", "hotel"),
        Entry("օդանավակայան", "аэропорт", "airport"),
        Entry("կայարան", "вокзал", "station"),
        Entry("տոմս", "билет", "ticket"),
        Entry("թանկ", "дорого", "expensive"),
        Entry("էժան", "дешево", "cheap"),

        // Menu items and table headers from real restaurant receipts (DSC_0036)
        Entry("Հալապենյոյով և պանրով կրոկետներ", "Крокеты с халапеньо и сыром", "Jalapeno and cheese croquettes"),
        Entry("Տավարի միս թայերեն ձևով", "Говядина по-тайски", "Thai-style beef"),
        Entry("Տավարի քյաբաբ", "Кябаб из говядины", "Beef kebab"),
        Entry("Բիֆսթեյք 4 պանիր", "Бифштекс 4 сыра", "Beefsteak with 4 cheeses"),
        Entry("Հատապտղային մորս", "Ягодный морс", "Berry mors"),
        Entry("Աղցան Կապրեզե", "Салат Капрезе", "Caprese salad"),
        Entry("Թոմ Յամ", "Том Ям", "Tom Yam"),
        Entry("Սպասարկում", "Обслуживание", "Service"),
        Entry("Անվանումը", "Наименование", "Name"),
        Entry("Վերջնահաշիվ", "Итого", "Total"),
        Entry("Բիֆսթեյք", "Бифштекс", "Beefsteak"),
        Entry("Եգերմեյստեր", "Егермейстер", "Jagermeister"),
        Entry("Մոխիտո", "Мохито", "Mojito"),
        Entry("Սթեյք", "Стейк", "Steak"),
        Entry("բուսական", "растительный", "vegetable"),
        Entry("Աղցան", "Салат", "Salad"),
        Entry("Կապրեզե", "Капрезе", "Caprese"),
        Entry("Հատապտղային", "ягодный", "berry"),
        Entry("մորս", "морс", "mors"),
        Entry("քյաբաբ", "кябаб", "kebab"),
        Entry("կրոկետներ", "крокеты", "croquettes"),
        Entry("Հալապենյո", "Халапеньо", "Jalapeno"),
        Entry("մլ", "мл", "ml"),
        // Official form headings from Armenian tax documents
        Entry("ՕՐԻՆԱԿԵԼԻ ՁԵՎ", "ОБРАЗЕЦ ФОРМЫ", "SAMPLE FORM"),
        Entry("ՀՎԱՀ", "ИНН", "TIN"),
        // Currency exchange receipts (DSC_0034)
        Entry(
            "ԱՐՏԱՐԺՈՒՅԹԻ ԱՌՔ ՈՒ ՎԱՃԱՌՔԻ ՎԵՐԱԲԵՐՅԱԼ ԱՆԴՈՐՐԱԳԻՐ",
            "Квитанция о покупке и продаже валюты",
            "Currency exchange receipt",
        ),
        Entry("Փոխանակման կետ", "Обменный пункт", "Exchange office"),
        Entry("Փոխանակման փոխարժեք", "Обменный курс", "Exchange rate"),
        Entry("Գործարքի մանրամասնություններ", "Детали сделки", "Transaction details"),
        Entry("Գործարքի տեսակը", "Тип сделки", "Transaction type"),
        Entry("Արտոնագիր", "Лицензия", "License"),
        Entry("Հաճախորդ", "Клиент", "Customer"),
        Entry("Փաստաթուղթ", "Документ", "Document"),
        Entry("ԱՄՆ դոլար", "доллар США", "US dollar"),
        Entry("հազար", "тысяча", "thousand"),
        Entry("Համար#", "Номер", "Number"),
        // OCR often reads the final ր as հ on fiscal receipts.
        Entry("Համարհ", "Номер", "Number"),
    ).distinctBy { it.hy.lowercase() }
        .sortedByDescending { it.hy.length }

    fun label(type: ReceiptFieldType, language: Language): String = when (type) {
        ReceiptFieldType.TOTAL -> if (language == Language.RU) "Общая сумма" else "Total"
        ReceiptFieldType.DISCOUNT -> if (language == Language.RU) "Скидка" else "Discount"
        ReceiptFieldType.VAT -> if (language == Language.RU) "НДС" else "VAT"
        ReceiptFieldType.DATE -> if (language == Language.RU) "Дата" else "Date"
        ReceiptFieldType.TIME -> if (language == Language.RU) "Время" else "Time"
        ReceiptFieldType.PHONE -> if (language == Language.RU) "Телефон" else "Phone"
        ReceiptFieldType.STORE -> if (language == Language.RU) "Магазин" else "Store"
        ReceiptFieldType.PREPAYMENT -> if (language == Language.RU) "Предоплата" else "Prepayment"
        ReceiptFieldType.PAYMENT_METHOD -> if (language == Language.RU) "Способ оплаты" else "Payment method"
        ReceiptFieldType.QUANTITY -> if (language == Language.RU) "Количество" else "Quantity"
        ReceiptFieldType.PRICE -> if (language == Language.RU) "Цена" else "Price"
        ReceiptFieldType.ITEM -> if (language == Language.RU) "Товар" else "Item"
        ReceiptFieldType.BILL -> if (language == Language.RU) "Счёт" else "Bill"
        ReceiptFieldType.AGENT -> if (language == Language.RU) "Агент" else "Agent"
        ReceiptFieldType.CURRENCY -> if (language == Language.RU) "Валюта" else "Currency"
        ReceiptFieldType.UNKNOWN -> if (language == Language.RU) "Поле" else "Field"
    }

    fun translateTerm(term: String, language: Language): String? {
        val canonical = canonicalSpelling(term)
        val entry = entries.firstOrNull { canonicalSpelling(it.hy) == canonical } ?: return null
        return if (language == Language.RU) entry.ru else entry.en
    }

    /**
     * Translates one line only if the glossary covers all Armenian words in it;
     * digits, Latin brands and punctuation are left as-is. Returns null when the
     * line has no Armenian or still contains Armenian after replacement, so the
     * caller can fall back to NMT instead of producing a half-translated line.
     */
    fun translateLine(line: String, language: Language): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || !ArmenianTextFilter.hasArmenian(trimmed)) return null
        translateTerm(trimmed, language)?.let { return it }
        val translated = translatePhrase(trimmed, language)
        return translated.takeIf { !ArmenianTextFilter.hasArmenian(it) }
    }

    /**
     * Replaces known whole words/phrases. Longer phrases are applied first, so
     * "Կրեդիտ քարտ" wins over the separate words.
     */
    fun translatePhrase(phrase: String, language: Language): String {
        var result = phrase
        for (entry in entries) {
            val pattern = Regex(
                "(?<![\\p{L}])${spellingPattern(entry.hy)}(?![\\p{L}])",
                RegexOption.IGNORE_CASE,
            )
            val replacement = if (language == Language.RU) entry.ru else entry.en
            result = pattern.replace(result, replacement)
        }
        return result
    }

    /**
     * Unicode NFKC decomposes the Armenian ligature `և` (U+0587) into `եւ`
     * (U+0565 U+0582), so OCR text reaches the glossary in a different spelling
     * than the entries. Both spellings must match each other.
     */
    private fun canonicalSpelling(text: String): String =
        text.trim().replace(LIGATURE_EV, LETTERS_EV).lowercase()

    private fun spellingPattern(text: String): String {
        val builder = StringBuilder(text.length + 8)
        var index = 0
        while (index < text.length) {
            when {
                text.startsWith(LETTERS_EV, index) -> {
                    builder.append(EV_PATTERN)
                    index += 2
                }
                text[index] == '\u0587' -> {
                    builder.append(EV_PATTERN)
                    index += 1
                }
                else -> {
                    builder.append(Regex.escape(text[index].toString()))
                    index += 1
                }
            }
        }
        return builder.toString()
    }

    private const val LIGATURE_EV = "\u0587"
    private const val LETTERS_EV = "\u0565\u0582"
    private const val EV_PATTERN = "(?:\u0587|\u0565\u0582)"

    fun localizeCurrency(currency: String, language: Language): String = when (currency.trim()) {
        "դրամ", "֏" -> if (language == Language.RU) "драм" else "drams"
        "AMD" -> "AMD"
        "\$" -> "\$"
        "€" -> "€"
        else -> currency.trim()
    }

    fun localizeUnit(unit: String, language: Language): String = when (unit.trim().lowercase()) {
        "հատ" -> if (language == Language.RU) "шт." else "pcs"
        "լ" -> if (language == Language.RU) "л" else "L"
        "կգ" -> if (language == Language.RU) "кг" else "kg"
        "գրամ" -> if (language == Language.RU) "г" else "g"
        else -> unit.trim()
    }
}
