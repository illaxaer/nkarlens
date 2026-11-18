package dev.nkarlens.text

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
        Entry("մուտք", "вход", "entrance"),
        Entry("ելք", "выход", "exit"),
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
        val entry = entries.firstOrNull { it.hy.equals(term.trim(), ignoreCase = true) } ?: return null
        return if (language == Language.RU) entry.ru else entry.en
    }

    /**
     * Replaces known whole words/phrases. Longer phrases are applied first, so
     * "Կրեդիտ քարտ" wins over the separate words.
     */
    fun translatePhrase(phrase: String, language: Language): String {
        var result = phrase
        for (entry in entries) {
            val pattern = Regex(
                "(?<![\\p{L}])${Regex.escape(entry.hy)}(?![\\p{L}])",
                RegexOption.IGNORE_CASE,
            )
            val replacement = if (language == Language.RU) entry.ru else entry.en
            result = pattern.replace(result, replacement)
        }
        return result
    }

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
