package com.aimit.data

import com.aimit.domain.model.WatchlistCategory

data class SeedInstrumentSpec(
  val token: String,
  val symbol: String,
  val name: String,
  val exchangeSegment: String,
  val category: WatchlistCategory,
  val isPinned: Boolean = false,
  val lotSize: Long = 1L,
  val tickSize: Double = 0.05,
)

/**
 * Curated universe covering:
 * 1. Major Indian Indices (NSE/BSE)
 * 2. MCX Commodity Market Futures
 * 3. Top 500 NSE Equity Stocks (NIFTY 500 universe)
 *
 * Known Angel One tokens are pre-populated for instant offline/startup indexing and
 * reconciled dynamically with live tokens whenever OpenAPIScripMaster.json is downloaded.
 */
object MarketUniverseCatalog {

  val INDICES: List<SeedInstrumentSpec> =
    listOf(
      SeedInstrumentSpec("99926000", "NIFTY", "NIFTY 50", "NSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 25L),
      SeedInstrumentSpec("99926009", "BANKNIFTY", "NIFTY BANK", "NSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 15L),
      SeedInstrumentSpec("99926037", "FINNIFTY", "NIFTY FIN SERVICE", "NSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 25L),
      SeedInstrumentSpec("99926074", "MIDCPNIFTY", "NIFTY MIDCAP SELECT", "NSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 50L),
      SeedInstrumentSpec("99926017", "INDIAVIX", "INDIA VIX", "NSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 1L),
      SeedInstrumentSpec("99919000", "SENSEX", "BSE SENSEX", "BSE", WatchlistCategory.INDEX, isPinned = true, lotSize = 10L),
      SeedInstrumentSpec("99926008", "NIFTYIT", "NIFTY IT", "NSE", WatchlistCategory.INDEX, isPinned = false, lotSize = 1L),
      SeedInstrumentSpec("99926029", "NIFTYAUTO", "NIFTY AUTO", "NSE", WatchlistCategory.INDEX, isPinned = false, lotSize = 1L),
    )

  val COMMODITIES: List<SeedInstrumentSpec> =
    listOf(
      SeedInstrumentSpec("MCX_GOLD", "GOLD", "MCX Gold Benchmark", "MCX", WatchlistCategory.COMMODITY, isPinned = true, lotSize = 100L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_GOLDM", "GOLDM", "MCX Gold Mini", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 10L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_SILVER", "SILVER", "MCX Silver Benchmark", "MCX", WatchlistCategory.COMMODITY, isPinned = true, lotSize = 30L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_SILVERM", "SILVERM", "MCX Silver Mini", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 5L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_CRUDEOIL", "CRUDEOIL", "MCX Crude Oil", "MCX", WatchlistCategory.COMMODITY, isPinned = true, lotSize = 100L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_CRUDEOILM", "CRUDEOILM", "MCX Crude Oil Mini", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 10L, tickSize = 1.0),
      SeedInstrumentSpec("MCX_NATURALGAS", "NATURALGAS", "MCX Natural Gas", "MCX", WatchlistCategory.COMMODITY, isPinned = true, lotSize = 1250L, tickSize = 0.10),
      SeedInstrumentSpec("MCX_COPPER", "COPPER", "MCX Copper", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 2500L, tickSize = 0.05),
      SeedInstrumentSpec("MCX_ZINC", "ZINC", "MCX Zinc", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 5000L, tickSize = 0.05),
      SeedInstrumentSpec("MCX_ALUMINIUM", "ALUMINIUM", "MCX Aluminium", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 5000L, tickSize = 0.05),
      SeedInstrumentSpec("MCX_LEAD", "LEAD", "MCX Lead", "MCX", WatchlistCategory.COMMODITY, isPinned = false, lotSize = 5000L, tickSize = 0.05),
    )

  private val KNOWN_NSE_TOKENS: Map<String, String> =
    mapOf(
      "RELIANCE" to "2885",
      "TCS" to "11536",
      "HDFCBANK" to "1333",
      "ICICIBANK" to "4963",
      "BHARTIARTL" to "10604",
      "SBIN" to "3045",
      "INFY" to "1594",
      "LICI" to "9480",
      "ITC" to "1660",
      "HINDUNILVR" to "1394",
      "LT" to "11483",
      "BAJFINANCE" to "317",
      "HCLTECH" to "7229",
      "MARUTI" to "10999",
      "SUNPHARMA" to "3351",
      "ADANIENT" to "25",
      "KOTAKBANK" to "1922",
      "TITAN" to "3506",
      "ONGC" to "2475",
      "TATAMOTORS" to "3456",
      "NTPC" to "11630",
      "AXISBANK" to "5900",
      "ADANIPORTS" to "15083",
      "DMART" to "19913",
      "POWERGRID" to "14977",
      "ASIANPAINT" to "236",
      "ULTRACEMCO" to "11532",
      "BAJAJFINSV" to "16675",
      "COALINDIA" to "20374",
      "WIPRO" to "3787",
      "HAL" to "2303",
      "TATASTEEL" to "3499",
      "JSWSTEEL" to "11723",
      "M&M" to "2031",
      "BEL" to "383",
      "TRENT" to "1964",
      "INDIGO" to "11195",
      "ZOMATO" to "5097",
      "ETERNAL" to "5097",
      "JIOFIN" to "18143",
      "DLF" to "14732",
      "VBL" to "18921",
      "GRASIM" to "1232",
      "HINDALCO" to "1363",
      "NESTLEIND" to "17963",
      "TECHM" to "13538",
      "BPCL" to "526",
      "IOC" to "1624",
      "SBILIFE" to "21808",
      "HDFCLIFE" to "467",
      "DRREDDY" to "881",
      "CIPLA" to "694",
      "EICHERMOT" to "910",
      "BAJAJ-AUTO" to "16669",
      "HEROMOTOCO" to "1348",
      "BRITANNIA" to "547",
      "DIVISLAB" to "10940",
      "APOLLOHOSP" to "157",
      "TATACONSUM" to "3432",
      "INDUSINDBK" to "5258",
      "SHRIRAMFIN" to "4306",
    )

  // Complete Top 500 NSE Equity Symbols (NIFTY 50 + NIFTY NEXT 50 + MIDCAP 150 + SMALLCAP 250)
  val TOP_500_NSE_SYMBOLS: List<String> =
    listOf(
      // Nifty 50 & Large Caps (1-50)
      "RELIANCE", "TCS", "HDFCBANK", "BHARTIARTL", "ICICIBANK", "INFY", "SBIN", "HINDUNILVR", "ITC", "LT",
      "HCLTECH", "BAJFINANCE", "SUNPHARMA", "MARUTI", "KOTAKBANK", "AXISBANK", "M&M", "ULTRACEMCO", "TITAN", "NTPC",
      "ONGC", "TATAMOTORS", "ADANIENT", "ADANIPORTS", "POWERGRID", "BAJAJFINSV", "COALINDIA", "WIPRO", "JSWSTEEL", "ASIANPAINT",
      "NESTLEIND", "TATASTEEL", "TRENT", "BEL", "TECHM", "GRASIM", "HINDALCO", "SBILIFE", "HDFCLIFE", "BAJAJ-AUTO",
      "DRREDDY", "CIPLA", "EICHERMOT", "APOLLOHOSP", "TATACONSUM", "BRITANNIA", "HEROMOTOCO", "SHRIRAMFIN", "INDUSINDBK", "BPCL",
      // Nifty Next 50 & Large Caps (51-100)
      "HAL", "LICI", "DMART", "INDIGO", "JIOFIN", "DLF", "VBL", "IOC", "DIVISLAB", "PIDILITIND",
      "SIEMENS", "ABB", "CHOLAFIN", "GAIL", "ADANIPOWER", "ADANIGREEN", "ADANIENSOL", "ATGL", "AMBUJACEM", "VEDL",
      "BANKBARODA", "PNB", "CANBK", "UNIONBANK", "IOB", "RECLTD", "PFC", "IRFC", "RVNL", "MAZDOCK",
      "CGPOWER", "BHEL", "TORNTPHARM", "LUPIN", "ZYDUSLIFE", "MANKIND", "MAXHEALTH", "ICICIGI", "ICICIPRULI", "SBICARD",
      "HAVELLS", "TVSMOTOR", "MOTHERSON", "BOSCHLTD", "BAJAJHLDNG", "COLPAL", "DABUR", "GODREJCP", "MARICO", "MCDOWELL-N",
      // Midcap 150 Core (101-250)
      "SHREECEM", "JINDALSTEL", "SAIL", "NMDC", "NATIONALUM", "HINDCOPPER", "GMRINFRA", "INDUSTOWER", "POLYCAB", "DIXON",
      "PERSISTENT", "COFORGE", "MPHASIS", "LTIM", "LTTS", "KPITTECH", "TATAELXSI", "TATATECH", "CYIENT", "BSOFT",
      "OFSS", "SONACOMS", "BHARATFORG", "ASHOKLEY", "ESCORTS", "EXIDEIND", "AMARAJABAT", "BALKRISIND", "MRF", "APOLLOTYRE",
      "CEATLTD", "SUPREMEIND", "ASTRAL", "PIIND", "SRF", "UPL", "COROMANDEL", "FACT", "DEEPAKNTR", "NAVINFLUOR",
      "TATACHEM", "FLUOROCHEM", "ATUL", "VINATIORGA", "CLEAN", "ALKYLAMINE", "GALAXYSURF", "AARTIIND", "BALRAMCHIN", "EIDPARRY",
      "AUROPHARMA", "BIOCON", "ALKEM", "GLENMARK", "IPCALAB", "LAURUSLABS", "SYNGENE", "GLAND", "NATCOPHARM", "GRANULES",
      "AJANTPHARM", "JUBLPHARMA", "ABBOTINDIA", "SANOFI", "PFIZER", "GSKCONS", "FORTIS", "LALPATHLAB", "METROPOLIS", "ASTERDM",
      "NH", "KIMS", "MEDANTA", "RAINBOW", "VIJAYA", "MUTHOOTFIN", "MANAPPURAM", "CHOLAHLDNG", "M&MFIN", "LICHSGFIN",
      "PNBHOUSING", "CANFINHOME", "APTUS", "AAVAS", "HOMEFIRST", "POONAWALLA", "LTF", "SUNDARMFIN", "ABCAPITAL", "PEL",
      "PAYTM", "POLICYBZR", "NYKAA", "DELHIVERY", "CARTRADE", "ZOMATO", "ETERNAL", "SWIGGY", "IRCTC", "CONCOR",
      "TCIEXP", "VRL", "BLUEDART", "AEGISLOG", "GSPL", "IGL", "MGL", "GUJGASLTD", "PETRONET", "CASTROLIND",
      "GICRE", "NIACL", "STARHEALTH", "MFSL", "HDFCAMC", "NAM-INDIA", "UTIAMC", "CAMS", "KFINTECH", "CDSL",
      "BSE", "MCX", "ANGELONE", "IEX", "360ONE", "NUVAMA", "MOTILALOFS", "IIFL", "JMFINANCIL", "GEOJITFSL",
      "FEDERALBNK", "IDFCFIRSTB", "AUBANK", "BANDHANBNK", "RBLBANK", "KARURVYSYA", "CUB", "TMB", "CSBBANK", "SOUTHBANK",
      "INDIANB", "MAHABANK", "CENTRALBK", "UCOBANK", "BANKINDIA", "PSB", "YESBANK", "EQUITASBNK", "UJJIVANSFB", "SURYODAY",
      // Industrial, Infra, Defence, Power, Realty, Consumer, Smallcap 250 (251-500)
      "COCHINSHIP", "GRSE", "BDL", "DATAPATTNS", "PARAS", "MTARTECH", "SOLARINDS", "KAYNES", "SYRMA", "AVALON",
      "TITAGARH", "JWL", "TEXRAIL", "IRCON", "RITES", "NBCC", "HUDCO", "SJVN", "NHPC", "NLCINDIA",
      "TATAPOWER", "TORNTPOWER", "CESC", "JSWENERGY", "SUZLON", "INOXWIND", "KPIGREEN", "WAAREEENER", "PREMIERENE", "THERMAX",
      "CUMMINSIND", "KIRLOSENG", "KIRLOSBROS", "GRINDWELL", "CARBORUNIV", "SKFINDIA", "SCHAEFFLER", "TIMKEN", "AIAENG", "ELGIEQUIP",
      "KAJARIACER", "CERA", "SOMANYCERA", "CENTURYPLY", "GREENPANEL", "INDIAMART", "JUSTDIAL", "NAUKRI", "AFFLE", "ROUTE",
      "TATACOMM", "HFCL", "ITI", "TEJASNET", "STERLITE", "FINCABLES", "KEI", "APARINDS", "TRIVENI", "TRITURBINE",
      "OBEROIRLTY", "GODREJPROP", "PRESTIGE", "BRIGADE", "LODHA", "PHOENIXLTD", "SOBHA", "SUNTECK", "MAHLIFE", "KOLTEPATIL",
      "ACC", "DALBHARAT", "RAMCOCEM", "JKCEMENT", "JKLAKSHMI", "INDIACEM", "NUVOCO", "STARCEMENT", "ORIENTCEM", "BIRLACORPN",
      "VOLTAS", "BLUESTARCO", "WHIRLPOOL", "CROMPTON", "VGUARD", "ORIENTELEC", "SYMPHONY", "AMBER", "TTKPRESTIG", "BATAINDIA",
      "RELAXO", "METROBRAND", "CAMPUS", "MANYAVAR", "PAGEIND", "KPRMILL", "TRIDENT", "WELSPUNLIV", "ARVIND", "RAYMOND",
      "TITANIUM", "KALYANKJIL", "SENCO", "RAJESHEXPO", "PCJEWELLER", "PVRINOX", "SAREGAMA", "ZEEL", "SUNTV", "TV18BRDCST",
      "NETWORK18", "DBCORP", "JAGRAN", "DELTACORP", "NAZARA", "WONDERLA", "EIHOTEL", "INDHOTEL", "CHALET", "LEMONTREE",
      "JUNIPER", "SAMHI", "DEVYANI", "SAPPHIRE", "WESTLIFE", "JUBLFOOD", "BARBEQUE", "RBA", "UBL", "RADICO",
      "SULA", "PGHH", "GILLETTE", "EMAMILTD", "JYOTHYLAB", "BAJAJCON", "GODREJIND", "BIKAJI", "VARUN", "AWL",
      "PATANJALI", "KRBL", "LTFOODS", "ZYDUSWELL", "HATSUN", "DODLA", "HERITGFOOD", "PARAGMILK", "CCL", "TATACOFFEE",
      "BBTC", "BOMBAYBURM", "FINPIPE", "PRINCEPIPE", "NILKAMAL", "VIPIND", "SAFARI", "ASAHIINDIA", "BORORENEW", "GRAPHITE",
      "HEG", "GULFOILLUB", "TIDEWATER", "SAVITA", "PANAMAPET", "CONFIPET", "CHAMBLFERT", "GNFC", "GSFC", "RCF",
      "NFL", "DEEPAKFERT", "SPIC", "MADRASFERT", "PARADEEP", "DHANUKA", "RALLIS", "BAYERCROP", "SHARDACROP", "SUMICHEM",
      "GODREJAGRO", "KAVERISEED", "VENKEYS", "AVANTIFEED", "APEX", "WATERBASE", "KAUSHALYA", "WELCORP", "JINDALSAW", "MAHSEAMLES",
      "RATNAMANI", "APLAPOLLO", "JTLIND", "SURYAROSNI", "HITECH", "SHYAMMETL", "GPIL", "MOIL", "GMDC", "SANDUMA",
      "JSWHL", "KSL", "SUNFLAG", "USHA", "USHAMART", "PRAKASH", "IMFA", "MAITHANALL", "VEDANT", "HINDZINC",
      "GMDCLTD", "OIL", "CHENNPETRO", "MRPL", "HINDPETRO", "RELIANCEPP", "LINDEINDIA", "SOLAR", "SUDARSCHEM", "NEOGEN",
      "ROSSARI", "FINEORG", "ANURAS", "TATVA", "AETHER", "PCBL", "NOCIL", "PHILIPCARB", "RAIN", "GOACARBON",
      "GARFIBRES", "SRFTECH", "WELENT", "KNRCON", "PNCINFRA", "HGINFRA", "GRINFRA", "NCC", "ASHOKA", "DILIPBUILD",
      "IRB", "ITDCEM", "JKIL", "PSPPROJECT", "AHLUCONT", "KALPATPOWR", "KPIL", "KEC", "POWERMECH", "TECHNOE",
      "VAIBHAVGBL", "TANLA", "INTELLECT", "NEWGEN", "RATEGAIN", "LATENTVIEW", "MASTEK", "ZENSARTECH", "SONATSOFTW", "HAPPSTMNDS",
      "ECLERX", "FSL", "REDINGTON", "INGERRAND", "HONAUT", "3MINDIA", "ABBOTT", "ASTRAZEN", "ERIS", "GLAXO",
      "JBCHEPHARM", "MARKSANS", "FDC", "INDOCO", "NEULANDLAB", "SUVENPHAR", "DIVIS", "TORNT", "CAPLIPOINT", "AARTIDRUGS",
      "SHILPAMED", "STAR", "THYROCARE", "KRSNAA", "YATHARTH", "JUPITER", "MAXIND", "POLYMED", "TARSONS", "SYMPHONYIN",
      "ZFCVINDIA", "SUNDRMFAST", "ENDURANCE", "CRAFTSMAN", "SANSERA", "SUPRAJIT", "GABRIEL", "LUMAXIND", "FIEMIND", "VARROC",
      "PRICOLLTD", "SUBROS", "UNOMINDA", "MINDA", "FIEM", "SHARDAMOTR", "JAMNAAUTO", "MMFL", "RANEHOLDIN", "RKFORGE",
      "MMFORGE", "BHARATSE", "WHEELS", "TVSSRICHAK", "JKTYRE", "GOODYEAR", "TVSHLD", "OLECTRA", "JBMA", "FORCEMOT",
    )
      .distinct()
      .take(500)

  val FUTURES_CONTRACTS: List<SeedInstrumentSpec> =
    listOf(
      SeedInstrumentSpec("NFO_NIFTY_FUT", "NIFTY FUT", "NIFTY Nearest Expiry Future", "NFO", WatchlistCategory.FUTURES, isPinned = true, lotSize = 25L),
      SeedInstrumentSpec("NFO_BANKNIFTY_FUT", "BANKNIFTY FUT", "BANKNIFTY Nearest Expiry Future", "NFO", WatchlistCategory.FUTURES, isPinned = true, lotSize = 15L),
      SeedInstrumentSpec("NFO_FINNIFTY_FUT", "FINNIFTY FUT", "FINNIFTY Nearest Expiry Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 25L),
      SeedInstrumentSpec("NFO_MIDCPNIFTY_FUT", "MIDCPNIFTY FUT", "MIDCPNIFTY Nearest Expiry Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 50L),
      SeedInstrumentSpec("BFO_SENSEX_FUT", "SENSEX FUT", "BSE SENSEX Nearest Expiry Future", "BFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 10L),
      SeedInstrumentSpec("NFO_RELIANCE_FUT", "RELIANCE FUT", "RELIANCE F&O Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 250L),
      SeedInstrumentSpec("NFO_HDFCBANK_FUT", "HDFCBANK FUT", "HDFCBANK F&O Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 550L),
      SeedInstrumentSpec("NFO_TCS_FUT", "TCS FUT", "TCS F&O Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 175L),
      SeedInstrumentSpec("NFO_ICICIBANK_FUT", "ICICIBANK FUT", "ICICIBANK F&O Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 700L),
      SeedInstrumentSpec("NFO_SBIN_FUT", "SBIN FUT", "SBIN F&O Future", "NFO", WatchlistCategory.FUTURES, isPinned = false, lotSize = 750L),
    )

  val OPTIONS_SEED_CONTRACTS: List<SeedInstrumentSpec> =
    listOf(
      SeedInstrumentSpec("NFO_NIFTY_ATM_CE", "NIFTY 24500 CE", "NIFTY Weekly Call Option", "NFO", WatchlistCategory.OPTIONS, isPinned = true, lotSize = 25L),
      SeedInstrumentSpec("NFO_NIFTY_ATM_PE", "NIFTY 24500 PE", "NIFTY Weekly Put Option", "NFO", WatchlistCategory.OPTIONS, isPinned = true, lotSize = 25L),
      SeedInstrumentSpec("NFO_BANKNIFTY_ATM_CE", "BANKNIFTY 52400 CE", "BANKNIFTY Weekly Call Option", "NFO", WatchlistCategory.OPTIONS, isPinned = true, lotSize = 15L),
      SeedInstrumentSpec("NFO_BANKNIFTY_ATM_PE", "BANKNIFTY 52400 PE", "BANKNIFTY Weekly Put Option", "NFO", WatchlistCategory.OPTIONS, isPinned = true, lotSize = 15L),
      SeedInstrumentSpec("BFO_SENSEX_ATM_CE", "SENSEX 80500 CE", "SENSEX Weekly Call Option", "BFO", WatchlistCategory.OPTIONS, isPinned = false, lotSize = 10L),
      SeedInstrumentSpec("BFO_SENSEX_ATM_PE", "SENSEX 80500 PE", "SENSEX Weekly Put Option", "BFO", WatchlistCategory.OPTIONS, isPinned = false, lotSize = 10L),
    )

  val DERIVATIVE_FO_CONTRACTS: List<SeedInstrumentSpec> = FUTURES_CONTRACTS

  val ALL_SEED_INSTRUMENTS: List<SeedInstrumentSpec> by lazy {
    val equities =
      TOP_500_NSE_SYMBOLS.mapIndexed { idx, sym ->
        val token = KNOWN_NSE_TOKENS[sym] ?: "NSE500_${idx + 1}_$sym"
        SeedInstrumentSpec(
          token = token,
          symbol = sym,
          name = "$sym NSE Equity",
          exchangeSegment = "NSE",
          category = WatchlistCategory.NSE500,
          isPinned = idx < 15,
          lotSize = 1L,
          tickSize = 0.05,
        )
      }
    INDICES + COMMODITIES + FUTURES_CONTRACTS + OPTIONS_SEED_CONTRACTS + equities
  }
}
