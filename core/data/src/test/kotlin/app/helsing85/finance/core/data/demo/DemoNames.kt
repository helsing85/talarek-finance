package app.helsing85.finance.core.data.demo

/**
 * Every name the demo data uses, in one language. All of it is made up for the help pages' screenshots.
 * [scale] turns the amounts, written for a złoty household, into the main currency's (about 4 złoty to the euro).
 */
data class DemoNames(
    val language: String,
    val main: String,
    val foreign: String,
    val broker: String,
    val scale: Double,
    val groups: Groups,
    val accounts: Accounts,
    val categories: Categories,
    val projects: Projects,
    val payees: Payees,
    val memos: Memos,
    val budgets: Budgets,
    val reports: Reports,
) {
    data class Groups(val everyday: String, val savings: String, val debts: String)

    data class Accounts(
        val current: String, val currentNote: String,
        val wallet: String,
        val card: String, val cardNote: String,
        val savings: String,
        val foreign: String,
        val brokerage: String,
        val retirement: String,
        val loan: String, val loanNote: String,
        val oldSavings: String,
    )

    data class Categories(
        val income: String, val salary: String, val bonus: String, val interest: String, val dividends: String,
        val home: String, val rent: String, val electricity: String, val internet: String, val repairs: String,
        val food: String, val groceries: String, val eatingOut: String,
        val transport: String, val fuel: String, val publicTransport: String, val insurance: String, val service: String,
        val household: String, val leisure: String, val sport: String, val cinema: String, val travel: String,
        val health: String, val pharmacy: String, val phone: String, val gifts: String,
    )

    data class Projects(val holiday: String, val renovation: String, val kitchen: String, val garden: String)

    data class Payees(
        val employer: String, val landlord: String, val power: String, val isp: String, val mobile: String,
        val supermarkets: List<String>, val restaurants: List<String>, val fuel: List<String>,
        val transit: String, val insurer: String, val garage: String, val diy: String, val pharmacy: String,
        val gym: String, val cinema: String, val hotel: String, val airline: String, val bank: String, val broker: String,
        val furniture: String,
    )

    data class Memos(
        val lunch: String, val birthday: String, val dinner: String, val paint: String, val tiles: String,
        val seeds: String, val flights: String, val cashMachine: String, val monthlySaving: String,
        val cardRepayment: String, val loanInstalment: String, val exchange: String, val returned: String,
    )

    data class Budgets(val groceries: String, val eatingOut: String, val holiday: String, val car: String, val description: String)

    data class Reports(val expenses: String, val payees: String, val cashFlow: String, val monthly: String, val holiday: String, val accounts: String)

    companion object {
        val ENGLISH = DemoNames(
            language = "en", main = "EUR", foreign = "USD", broker = "GBP", scale = 0.25,
            groups = Groups("Everyday", "Savings", "Debts"),
            accounts = Accounts(
                "Current account", "Salary and bills", "Wallet", "Credit card", "Paid off monthly", "Savings",
                "Dollar account", "Brokerage", "Retirement", "Car loan", "Five years", "Old savings",
            ),
            categories = Categories(
                "Income", "Salary", "Bonus", "Interest", "Dividends",
                "Home", "Rent", "Electricity", "Internet", "Repairs",
                "Food", "Groceries", "Eating out",
                "Transport", "Fuel", "Public transport", "Insurance", "Service",
                "Household", "Leisure", "Sport", "Cinema", "Travel",
                "Health", "Pharmacy", "Phone", "Gifts",
            ),
            projects = Projects("Summer holiday", "Renovation", "Kitchen", "Garden"),
            payees = Payees(
                "Northwind Ltd", "City Flats", "Bright Energy", "Fibrelink", "Talkwave",
                listOf("Green Basket", "FreshMart", "Corner Grocer"), listOf("Olive Tree", "Noodle Bar", "Café Lumen"),
                listOf("Fuel Point", "Roadstar"), "City Transit", "SafeDrive Insurance", "Wheel & Gear", "Builders' Yard",
                "Health Corner", "FitHub", "Starlight Cinema", "Seaside Hotel", "Blue Sky Air", "First Bank", "Atlas Invest",
                "Oak & Pine Furniture",
            ),
            memos = Memos(
                "Lunch with team", "Birthday present", "Dinner for two", "Paint and brushes", "Tiles",
                "Seeds and soil", "Return flights", "Cash machine", "Monthly saving", "Card repayment",
                "Loan instalment", "Currency exchange", "Returned item",
            ),
            budgets = Budgets("Groceries", "Eating out", "Summer holiday", "Car", "A limit for each month"),
            reports = Reports("Expenses this month", "Payees last month", "Cash flow", "Year by month", "Holiday spending", "Accounts"),
        )

        val POLISH = DemoNames(
            language = "pl", main = "PLN", foreign = "EUR", broker = "USD", scale = 1.0,
            groups = Groups("Na co dzień", "Oszczędności", "Długi"),
            accounts = Accounts(
                "Konto osobiste", "Pensja i rachunki", "Portfel", "Karta kredytowa", "Spłacana co miesiąc", "Oszczędności",
                "Konto w euro", "Rachunek maklerski", "IKE", "Kredyt na auto", "Pięć lat", "Stare oszczędności",
            ),
            categories = Categories(
                "Przychody", "Pensja", "Premia", "Odsetki", "Dywidendy",
                "Dom", "Czynsz", "Prąd", "Internet", "Naprawy",
                "Jedzenie", "Zakupy spożywcze", "Na mieście",
                "Transport", "Paliwo", "Komunikacja miejska", "Ubezpieczenie", "Serwis",
                "Chemia i drobiazgi", "Rozrywka", "Sport", "Kino", "Podróże",
                "Zdrowie", "Apteka", "Telefon", "Prezenty",
            ),
            projects = Projects("Wakacje", "Remont", "Kuchnia", "Ogród"),
            payees = Payees(
                "Północ Sp. z o.o.", "Mieszkania Miejskie", "Jasna Energia", "Światłowód Plus", "Gadu Mobile",
                listOf("Zielony Koszyk", "Świeży Market", "Sklep na Rogu"), listOf("Pod Oliwką", "Bar Makaron", "Kawiarnia Lumen"),
                listOf("Stacja Paliw Punkt", "Drogowiec"), "Komunikacja Miejska", "Bezpieczna Jazda", "Koło i Zębatka", "Skład Budowlany",
                "Apteka Zdrowie", "FitKlub", "Kino Gwiazda", "Hotel nad Morzem", "Niebieskie Linie", "Pierwszy Bank", "Atlas Inwestycje",
                "Meble Dąb i Sosna",
            ),
            memos = Memos(
                "Obiad z zespołem", "Prezent urodzinowy", "Kolacja we dwoje", "Farba i pędzle", "Płytki",
                "Nasiona i ziemia", "Bilety w obie strony", "Bankomat", "Co miesiąc na oszczędności", "Spłata karty",
                "Rata kredytu", "Wymiana waluty", "Zwrot towaru",
            ),
            budgets = Budgets("Zakupy spożywcze", "Na mieście", "Wakacje", "Samochód", "Limit na każdy miesiąc"),
            reports = Reports("Wydatki w tym miesiącu", "Odbiorcy w zeszłym miesiącu", "Przepływ pieniędzy", "Rok miesiąc po miesiącu", "Wydatki na wakacje", "Konta"),
        )
    }
}
