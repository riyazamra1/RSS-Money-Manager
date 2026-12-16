package com.riyaz.rssmoneymanager

/**
 * Sri Lankan banks listed by the Central Bank of Sri Lanka.
 * Logo files are served by the Association of Professional Bankers Sri Lanka (APBSL),
 * a professional banking-industry body. The IOB mark is the bank-authored SVG preserved
 * by Wikimedia Commons as a PNG preview. Missing official artwork is intentionally not
 * replaced with a fabricated or generic logo.
 */
data class BankLogoEntry(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val sourceNote: String = "APBSL bank-logo collection"
)

object SriLankanBankCatalog {
    private const val APBSL = "https://apbsl.com/images/partner-banks/bank-logos/"

    val banks = listOf(
        BankLogoEntry("amana", "Amana Bank PLC", APBSL + "Amana-Bank-logo.png"),
        BankLogoEntry("boc", "Bank of Ceylon", APBSL + "bank-of-ceylon.png"),
        BankLogoEntry("bank_of_china", "Bank of China Limited", APBSL + "bank-of-china-logo.png"),
        BankLogoEntry("cargills", "Cargills Bank PLC", APBSL + "cargills-bank-logo.png"),
        BankLogoEntry("citi", "Citibank, N.A.", APBSL + "citibank-logo.png"),
        BankLogoEntry("commercial", "Commercial Bank of Ceylon PLC", APBSL + "Commercial-Bank-of-Ceylon-PLC-logo.png"),
        BankLogoEntry("deutsche", "Deutsche Bank AG", APBSL + "deutsche-bank-logo.jpg"),
        BankLogoEntry("dfcc", "DFCC Bank PLC", APBSL + "DFCC-logo.jpg"),
        BankLogoEntry("hbl", "Habib Bank Ltd", APBSL + "hbl-bank-logo.png"),
        BankLogoEntry("hnb", "Hatton National Bank PLC", APBSL + "hatton-national-bank-logo.png"),
        BankLogoEntry("indian_bank", "Indian Bank", APBSL + "Indian-bank-logo.png"),
        BankLogoEntry("indian_overseas", "Indian Overseas Bank", "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/fc/Indian_Overseas_Bank_Logo.svg/330px-Indian_Overseas_Bank_Logo.svg.png", "Bank-authored logo via Wikimedia Commons"),
        BankLogoEntry("mcb", "MCB Bank Ltd", APBSL + "mcb-bank-logo.png"),
        BankLogoEntry("ndb", "National Development Bank PLC", APBSL + "national-development-bank-logo.png"),
        BankLogoEntry("ntb", "Nations Trust Bank PLC", APBSL + "ntb-logo.png"),
        BankLogoEntry("pan_asia", "Pan Asia Banking Corporation PLC", APBSL + "pan-asia-banking-logo.png"),
        BankLogoEntry("peoples", "People's Bank", APBSL + "peoples-bank-logo.png"),
        BankLogoEntry("public_bank", "Public Bank Berhad", APBSL + "public-bank-logo.JPG"),
        BankLogoEntry("sampath", "Sampath Bank PLC", APBSL + "Sampath-Bank-Logo.png"),
        BankLogoEntry("seylan", "Seylan Bank PLC", APBSL + "Seylan-logo.jpg"),
        BankLogoEntry("standard_chartered", "Standard Chartered Bank", APBSL + "standered-charted-logo.png"),
        BankLogoEntry("sbi", "State Bank of India", APBSL + "sbi-logo.png"),
        BankLogoEntry("hsbc", "The Hongkong & Shanghai Banking Corporation Ltd", APBSL + "hong-kong-shanghai-banking-logo.jpg"),
        BankLogoEntry("union", "Union Bank of Colombo PLC", APBSL + "union-bank-of-colombo-logo.jpg"),
        BankLogoEntry("hdfc", "Housing Development Finance Corporation Bank of Sri Lanka", APBSL + "hdfc-logo.png"),
        BankLogoEntry("nsb", "National Savings Bank", APBSL + "NSB-logo.png"),
        BankLogoEntry("rdb", "Pradeshiya Sanwardhana Bank (Regional Development Bank)", APBSL + "rdb-logo.jpg"),
        BankLogoEntry("sanasa", "Sanasa Development Bank PLC", APBSL + "sdb-logo.png"),
        BankLogoEntry("smib", "State Mortgage & Investment Bank", APBSL + "smib-logo.png"),
        BankLogoEntry("slsb", "Sri Lanka Savings Bank Ltd", null, "Official SLSB logo asset not available in the verified APBSL logo collection; awaiting bank-hosted asset")
    )

    fun find(id: String?): BankLogoEntry? = banks.firstOrNull { it.id == id }
}
