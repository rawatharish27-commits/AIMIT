package com.aimit.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

// --- Auth & Session ---

@Serializable
data class SmartApiLoginRequest(
  val clientcode: String,
  val password: String,
  val totp: String,
)

@Serializable
data class SmartApiLoginResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiSessionData? = null,
)

@Serializable
data class SmartApiSessionData(
  val jwtToken: String = "",
  val refreshToken: String = "",
  val feedToken: String = "",
)

@Serializable
data class SmartApiRefreshTokenRequest(
  val refreshToken: String,
)

@Serializable
data class SmartApiLogoutRequest(
  val clientcode: String,
)

@Serializable
data class SmartApiGenericResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
)

@Serializable
data class SmartApiProfileResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiProfileData? = null,
)

@Serializable
data class SmartApiProfileData(
  val clientcode: String = "",
  val name: String = "",
  val email: String = "",
  val mobileno: String = "",
  val exchanges: List<String> = emptyList(),
  val products: List<String> = emptyList(),
  val lastlogintime: String = "",
  val brokerid: String = "",
)

// --- Instruments & Search ---

@Serializable
data class SmartApiInstrumentDto(
  val token: String = "",
  val symbol: String = "",
  val name: String = "",
  val expiry: String = "",
  val strike: String = "-1",
  val lotsize: String = "1",
  val instrumenttype: String = "",
  val exch_seg: String = "",
  val tick_size: String = "0.05",
)

@Serializable
data class SmartApiSearchScripRequest(
  val exchange: String,
  val searchscrip: String,
)

@Serializable
data class SmartApiSearchScripResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiSearchScripItem> = emptyList(),
)

@Serializable
data class SmartApiSearchScripItem(
  val exchange: String = "",
  val tradingsymbol: String = "",
  val symboltoken: String = "",
)

// --- Historical Candles & OI ---

@Serializable
data class SmartApiHistoricalRequest(
  val exchange: String,
  val symboltoken: String,
  val interval: String,
  val fromdate: String,
  val todate: String,
)

@Serializable
data class SmartApiHistoricalResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<List<JsonPrimitive>> = emptyList(),
)

@Serializable
data class SmartApiOiPointDto(
  val time: String = "",
  val oi: Long = 0L,
)

@Serializable
data class SmartApiOiResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiOiPointDto> = emptyList(),
)

// --- Market Data Quote & LTP ---

@Serializable
data class SmartApiLtpRequest(
  val exchange: String,
  val tradingsymbol: String,
  val symboltoken: String,
)

@Serializable
data class SmartApiLtpResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiLtpData? = null,
)

@Serializable
data class SmartApiLtpData(
  val exchange: String = "",
  val tradingsymbol: String = "",
  val symboltoken: String = "",
  val open: Double = 0.0,
  val high: Double = 0.0,
  val low: Double = 0.0,
  val close: Double = 0.0,
  val ltp: Double = 0.0,
)

@Serializable
data class SmartApiMarketQuoteRequest(
  val mode: String, // "FULL", "OHLC", "LTP"
  val exchangeTokens: Map<String, List<String>>,
)

@Serializable
data class SmartApiMarketQuoteResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiMarketQuotePayload? = null,
)

@Serializable
data class SmartApiMarketQuotePayload(
  val fetched: List<SmartApiMarketQuoteItem> = emptyList(),
  val unfetched: List<SmartApiUnfetchedQuote> = emptyList(),
)

@Serializable
data class SmartApiUnfetchedQuote(
  val exchange: String = "",
  val symbolToken: String = "",
  val message: String = "",
  val errorCode: String = "",
)

@Serializable
data class SmartApiMarketQuoteItem(
  val exchange: String = "",
  val tradingSymbol: String = "",
  val symbolToken: String = "",
  val ltp: Double = 0.0,
  val open: Double = 0.0,
  val high: Double = 0.0,
  val low: Double = 0.0,
  val close: Double = 0.0,
  val lastTradeQty: Long = 0L,
  val exchFeedTime: String = "",
  val exchTradeTime: String = "",
  val netChange: Double = 0.0,
  val percentChange: Double = 0.0,
  val avgPrice: Double = 0.0,
  val tradeVolume: Long = 0L,
  val opnInterest: Long = 0L,
  val lowerCircuit: Double = 0.0,
  val upperCircuit: Double = 0.0,
  val totBuyQuan: Double = 0.0,
  val totSellQuan: Double = 0.0,
  val depth: SmartApiQuoteDepth? = null,
)

@Serializable
data class SmartApiQuoteDepth(
  val buy: List<SmartApiDepthLevelDto> = emptyList(),
  val sell: List<SmartApiDepthLevelDto> = emptyList(),
)

@Serializable
data class SmartApiDepthLevelDto(
  val price: Double = 0.0,
  val quantity: Long = 0L,
  val orders: Int = 0,
)

// --- Orders (Place, Modify, Cancel, OrderBook, TradeBook, Status) ---

@Serializable
data class SmartApiPlaceOrderRequest(
  val variety: String, // NORMAL, STOPLOSS, AMO, ROBO
  val tradingsymbol: String,
  val symboltoken: String,
  val transactiontype: String, // BUY, SELL
  val exchange: String, // NSE, BSE, NFO, MCX, CDS
  val ordertype: String, // MARKET, LIMIT, STOPLOSS_LIMIT, STOPLOSS_MARKET
  val producttype: String, // INTRADAY, DELIVERY, CARRYFORWARD, MARGIN, BO, CO
  val duration: String, // DAY, IOC
  val price: String = "0",
  val triggerprice: String = "0",
  val squareoff: String = "0",
  val stoploss: String = "0",
  val trailingStopLoss: String = "0",
  val quantity: String,
  val disclosedquantity: String = "0",
  val ordertag: String = "AIMIT",
)

@Serializable
data class SmartApiModifyOrderRequest(
  val variety: String,
  val orderid: String,
  val ordertype: String,
  val producttype: String,
  val duration: String,
  val price: String,
  val triggerprice: String = "0",
  val quantity: String,
  val tradingsymbol: String,
  val symboltoken: String,
  val exchange: String,
)

@Serializable
data class SmartApiCancelOrderRequest(
  val variety: String,
  val orderid: String,
)

@Serializable
data class SmartApiOrderActionResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiOrderActionData? = null,
)

@Serializable
data class SmartApiOrderActionData(
  val script: String = "",
  val orderid: String = "",
  val uniqueorderid: String = "",
)

@Serializable
data class SmartApiOrderBookResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiOrderBookItem>? = null,
)

@Serializable
data class SmartApiIndividualOrderResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiOrderBookItem? = null,
)

@Serializable
data class SmartApiOrderBookItem(
  val variety: String = "",
  val ordertype: String = "",
  val producttype: String = "",
  val duration: String = "",
  val price: Double = 0.0,
  val triggerprice: Double = 0.0,
  val quantity: String = "0",
  val disclosedquantity: String = "0",
  val squareoff: Double = 0.0,
  val stoploss: Double = 0.0,
  val tradingsymbol: String = "",
  val transactiontype: String = "",
  val exchange: String = "",
  val symboltoken: String = "",
  val averageprice: Double = 0.0,
  val filledshares: String = "0",
  val unfilledshares: String = "0",
  val orderid: String = "",
  val text: String = "",
  val status: String = "",
  val orderstatus: String = "",
  val updatetime: String = "",
  val exchtime: String = "",
  val uniqueorderid: String = "",
  val ordertag: String = "",
)

@Serializable
data class SmartApiTradeBookResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiTradeBookItem>? = null,
)

@Serializable
data class SmartApiTradeBookItem(
  val exchange: String = "",
  val producttype: String = "",
  val tradingsymbol: String = "",
  val instrumenttype: String = "",
  val symboltoken: String = "",
  val transactiontype: String = "",
  val tradevalue: String = "",
  val fillprice: String = "0",
  val fillsize: String = "0",
  val orderid: String = "",
  val fillid: String = "",
  val filltime: String = "",
)

// --- Estimate Charges & Margin Calculator ---

@Serializable
data class SmartApiEstimateChargesOrder(
  val product_type: String,
  val transaction_type: String,
  val exchange: String,
  val symbol_name: String,
  val token: String,
  val quantity: String,
  val price: String,
)

@Serializable
data class SmartApiEstimateChargesRequest(
  val orders: List<SmartApiEstimateChargesOrder>,
)

@Serializable
data class SmartApiEstimateChargesResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiChargesSummaryData? = null,
)

@Serializable
data class SmartApiChargesSummaryData(
  val summary: SmartApiChargesSummary? = null,
)

@Serializable
data class SmartApiChargesSummary(
  val total_charges: Double = 0.0,
  val trade_value: Double = 0.0,
)

@Serializable
data class SmartApiMarginPositionRequest(
  val exchange: String,
  val qty: Int,
  val price: Double,
  val productType: String,
  val token: String,
  val tradeType: String,
)

@Serializable
data class SmartApiMarginBatchRequest(
  val positions: List<SmartApiMarginPositionRequest>,
)

@Serializable
data class SmartApiMarginBatchResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiMarginBatchData? = null,
)

@Serializable
data class SmartApiMarginBatchData(
  val totalMarginRequired: Double = 0.0,
)

// --- GTT Rules ---

@Serializable
data class SmartApiGttCreateRequest(
  val tradingsymbol: String,
  val symboltoken: String,
  val exchange: String,
  val transactiontype: String,
  val producttype: String,
  val price: Double,
  val qty: Int,
  val disclosedqty: Int = 0,
  val triggerprice: Double,
  val timeperiod: Int = 365,
)

@Serializable
data class SmartApiGttRuleListRequest(
  val status: List<String> = listOf("NEW", "ACTIVE"),
  val page: Int = 1,
  val count: Int = 20,
)

@Serializable
data class SmartApiGttActionResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiGttIdData? = null,
)

@Serializable
data class SmartApiGttIdData(
  val id: Long = 0L,
)

@Serializable
data class SmartApiGttRuleListResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiGttRuleItem>? = null,
)

@Serializable
data class SmartApiGttRuleItem(
  val id: Long = 0L,
  val tradingsymbol: String = "",
  val symboltoken: String = "",
  val exchange: String = "",
  val transactiontype: String = "",
  val producttype: String = "",
  val price: Double = 0.0,
  val qty: Int = 0,
  val triggerprice: Double = 0.0,
  val status: String = "",
  val createddate: String = "",
  val expirydate: String = "",
)

// --- Portfolio, RMS, Holdings, Positions ---

@Serializable
data class SmartApiRmsResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiRmsData? = null,
)

@Serializable
data class SmartApiRmsData(
  val net: String = "0.00",
  val availablecash: String = "0.00",
  val availableintradaypayin: String = "0.00",
  val availablelimit: String = "0.00",
  val collateral: String = "0.00",
  val m2munrealised: String = "0.00",
  val m2mrealised: String = "0.00",
  val utiliseddebits: String = "0.00",
  val utilisedspan: String = "0.00",
  val utilisedexposure: String = "0.00",
  val utilisedturnover: String = "0.00",
)

@Serializable
data class SmartApiHoldingItem(
  val tradingsymbol: String = "",
  val exchange: String = "",
  val isin: String = "",
  val t1quantity: Int = 0,
  val realisedquantity: Int = 0,
  val quantity: Int = 0,
  val authorisedquantity: Int = 0,
  val product: String = "",
  val collateralquantity: Int? = null,
  val symboltoken: String = "",
  val averageprice: Double = 0.0,
  val ltp: Double = 0.0,
  val close: Double = 0.0,
  val profitandloss: Double = 0.0,
  val pnlpercentage: Double = 0.0,
)

@Serializable
data class SmartApiTotalHoldingSummary(
  val totalholdingvalue: Double = 0.0,
  val totalinvvalue: Double = 0.0,
  val totalprofitandloss: Double = 0.0,
  val totalpnlpercentage: Double = 0.0,
)

@Serializable
data class SmartApiAllHoldingData(
  val holdings: List<SmartApiHoldingItem> = emptyList(),
  val totalholding: SmartApiTotalHoldingSummary? = null,
)

@Serializable
data class SmartApiAllHoldingResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiAllHoldingData? = null,
)

@Serializable
data class SmartApiHoldingListResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiHoldingItem>? = null,
)

@Serializable
data class SmartApiPositionResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<SmartApiPositionItem>? = null,
)

@Serializable
data class SmartApiPositionItem(
  val exchange: String = "",
  val symboltoken: String = "",
  val producttype: String = "",
  val tradingsymbol: String = "",
  val symbolname: String = "",
  val instrumenttype: String = "",
  val lotsize: String = "1",
  val netqty: String = "0",
  val netvalue: String = "0",
  val buyqty: String = "0",
  val sellqty: String = "0",
  val buyavgprice: String = "0",
  val sellavgprice: String = "0",
  val totalbuyavgprice: String = "0",
  val totalsellavgprice: String = "0",
  val avgnetprice: String = "0",
  val realised: String = "0",
  val unrealised: String = "0",
  val pnl: String = "0",
  val ltp: String = "0",
  val close: String = "0",
)

@Serializable
data class SmartApiConvertPositionRequest(
  val exchange: String,
  val symboltoken: String,
  val oldproducttype: String,
  val newproducttype: String,
  val tradingsymbol: String,
  val transactiontype: String,
  val quantity: Int,
  val type: String = "DAY",
)
