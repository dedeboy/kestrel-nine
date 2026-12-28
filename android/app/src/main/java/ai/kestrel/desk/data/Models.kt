package ai.kestrel.desk.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class Snapshot(
    @SerialName("server_time") val serverTime: String = "",
    val version: String = "0.1.0",
    val mode: String = "LIVE_ONLY",
    val state: String = "UNPAIRED",
    val account: AccountDto = AccountDto(),
    val desk: DeskDto = DeskDto(),
    val latency: LatencyDto = LatencyDto(),
    val stats: TradeStatsDto = TradeStatsDto(),
    val positions: List<PositionDto> = emptyList(),
    val signals: List<SignalDto> = emptyList(),
    @SerialName("last_cycle") val lastCycle: LastCycleDto? = null,
    val agents: List<AgentDto> = emptyList(),
    val strategies: List<StrategyDto> = emptyList(),
    val events: List<EventDto> = emptyList(),
    val ledger: LedgerDto = LedgerDto(),
    val config: DeskConfigDto = DeskConfigDto(),
    @SerialName("equity_curve") val equityCurve: List<EquityPointDto> = emptyList(),
    @SerialName("learning_events") val learningEvents: List<LearningEventDto> = emptyList(),
    val providers: List<ProviderDto> = emptyList(),
)

@Serializable
data class AccountDto(
    val paired: Boolean = false,
    @SerialName("provider_id") val providerId: String = "",
    @SerialName("provider_name") val providerName: String = "",
    val login: String = "",
    val server: String = "",
    val broker: String = "",
    val currency: String = "USD",
    @SerialName("account_type") val accountType: String = "UNKNOWN",
    val leverage: Double = 0.0,
    val balance: Double = 0.0,
    val equity: Double = 0.0,
    val margin: Double = 0.0,
    @SerialName("free_margin") val freeMargin: Double = 0.0,
    @SerialName("margin_level") val marginLevel: Double = 0.0,
    @SerialName("trade_allowed") val tradeAllowed: Boolean = false,
    val connected: Boolean = false,
    val status: String = "unpaired",
    @SerialName("status_detail") val statusDetail: String = "",
    val armed: Boolean = false,
    val state: String = "UNPAIRED",
    @SerialName("day_start_equity") val dayStartEquity: Double = 0.0,
    @SerialName("daily_pnl") val dailyPnl: Double = 0.0,
    @SerialName("daily_pnl_pct") val dailyPnlPct: Double = 0.0,
    @SerialName("daily_loss_limit_pct") val dailyLossLimitPct: Double = 2.0,
    @SerialName("daily_halted") val dailyHalted: Boolean = false,
)

@Serializable
data class DeskDto(
    @SerialName("target_cycle_ms") val targetCycleMs: Double = 9.0,
    @SerialName("ticks_processed") val ticksProcessed: Long = 0,
    @SerialName("ticks_dropped") val ticksDropped: Long = 0,
    @SerialName("queue_depth") val queueDepth: Int = 0,
    @SerialName("pending_symbols") val pendingSymbols: List<String> = emptyList(),
    @SerialName("active_symbols") val activeSymbols: List<String> = emptyList(),
    @SerialName("connector_error") val connectorError: String? = null,
)

@Serializable
data class LatencyDto(
    @SerialName("budget_ms") val budgetMs: Double = 9.0,
    @SerialName("cycle_last_ms") val cycleLastMs: Double = 0.0,
    @SerialName("cycle_p50_ms") val cycleP50Ms: Double = 0.0,
    @SerialName("cycle_p95_ms") val cycleP95Ms: Double = 0.0,
    @SerialName("cycle_p99_ms") val cycleP99Ms: Double = 0.0,
    @SerialName("cycle_avg_ms") val cycleAvgMs: Double = 0.0,
    @SerialName("cycle_max_ms") val cycleMaxMs: Double = 0.0,
    @SerialName("cycle_samples") val cycleSamples: Int = 0,
    @SerialName("within_budget_pct") val withinBudgetPct: Double = 100.0,
    @SerialName("exec_p50_ms") val execP50Ms: Double = 0.0,
    @SerialName("exec_p95_ms") val execP95Ms: Double = 0.0,
    @SerialName("exec_samples") val execSamples: Int = 0,
    @SerialName("scope_note") val scopeNote: String = "",
)

@Serializable
data class TradeStatsDto(
    @SerialName("total_trades") val totalTrades: Int = 0,
    @SerialName("closed_trades") val closedTrades: Int = 0,
    @SerialName("open_trades") val openTrades: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    @SerialName("win_rate") val winRate: Double = 0.0,
    @SerialName("total_pnl") val totalPnl: Double = 0.0,
    @SerialName("gross_profit") val grossProfit: Double = 0.0,
    @SerialName("gross_loss") val grossLoss: Double = 0.0,
    @SerialName("profit_factor") val profitFactor: Double = 0.0,
    @SerialName("average_win") val averageWin: Double = 0.0,
    @SerialName("average_loss") val averageLoss: Double = 0.0,
    @SerialName("max_drawdown") val maxDrawdown: Double = 0.0,
    @SerialName("realized_curve") val realizedCurve: List<Double> = emptyList(),
)

@Serializable
data class PositionDto(
    val id: String = "",
    val symbol: String = "",
    val side: String = "BUY",
    val volume: Double = 0.0,
    @SerialName("open_price") val openPrice: Double = 0.0,
    @SerialName("current_price") val currentPrice: Double = 0.0,
    @SerialName("stop_loss") val stopLoss: Double? = null,
    @SerialName("take_profit") val takeProfit: Double? = null,
    @SerialName("unrealized_pnl") val unrealizedPnl: Double = 0.0,
    @SerialName("realized_pnl") val realizedPnl: Double = 0.0,
    val swap: Double = 0.0,
    val profit: Double = 0.0,
    @SerialName("opened_at") val openedAt: String = "",
    val comment: String = "",
    @SerialName("client_id") val clientId: String = "",
    @SerialName("partial_done") val partialDone: Boolean = false,
)

@Serializable
data class SignalDto(
    val symbol: String = "",
    val direction: Int = 0,
    val side: String? = null,
    val score: Double = 0.0,
    val consensus: Double = 0.0,
    val agreeing: Int = 0,
    val active: Int = 0,
    val tradeable: Boolean = false,
    val reason: String = "",
    val regime: String = "",
    @SerialName("projected_move") val projectedMove: Double = 0.0,
    val spread: Double = 0.0,
    @SerialName("cost_buffer") val costBuffer: Double = 0.0,
    @SerialName("target_r_multiple") val targetRMultiple: Double = 1.25,
    val votes: List<VoteDto> = emptyList(),
)

@Serializable
data class VoteDto(
    val agent: String = "",
    val callsign: String = "",
    val direction: Int = 0,
    val confidence: Double = 0.0,
    @SerialName("horizon_seconds") val horizonSeconds: Double = 0.0,
    val rationale: String = "",
    val features: Map<String, Double> = emptyMap(),
)

@Serializable
data class LastCycleDto(
    val symbol: String = "",
    val at: String = "",
    @SerialName("cycle_ms") val cycleMs: Double = 0.0,
    @SerialName("budget_ms") val budgetMs: Double = 9.0,
    val decision: SignalDto? = null,
)

@Serializable
data class AgentDto(
    val id: String = "",
    val callsign: String = "",
    val name: String = "",
    val role: String = "",
    @SerialName("focus_symbol") val focusSymbol: String = "",
    val weight: Double = 1.0,
    val wins: Int = 0,
    val losses: Int = 0,
    val accuracy: Double = 0.0,
    val pnl: Double = 0.0,
    val signal: String = "standby",
    val direction: Int = 0,
    val confidence: Double = 0.0,
    val rationale: String = "",
    @SerialName("horizon_seconds") val horizonSeconds: Double = 0.0,
    val features: Map<String, Double> = emptyMap(),
)

@Serializable
data class StrategyDto(
    val id: Int = 0,
    val symbol: String = "",
    val name: String = "",
    val version: Int = 1,
    val params: JsonElement? = null,
    val trades: Int = 0,
    val wins: Int = 0,
    val pnl: Double = 0.0,
    val weight: Double = 1.0,
    @SerialName("created_at") val createdAt: String = "",
    val active: Int = 1,
    @SerialName("win_rate") val winRate: Double = 0.0,
)

@Serializable
data class EventDto(
    val id: Int = 0,
    val ts: String = "",
    @SerialName("account_id") val accountId: Int? = null,
    @SerialName("trade_id") val tradeId: Int? = null,
    val type: String = "",
    val payload: JsonElement? = null,
)

@Serializable
data class LedgerDto(
    val trades: Int = 0,
    val events: Int = 0,
    @SerialName("trade_events") val tradeEvents: Int = 0,
    @SerialName("learning_events") val learningEvents: Int = 0,
    val strategies: Int = 0,
    @SerialName("append_only") val appendOnly: Boolean = true,
    val retention: String = "permanent",
)

@Serializable
data class DeskConfigDto(
    val symbols: List<String> = emptyList(),
    @SerialName("risk_per_trade_pct") val riskPerTradePct: Double = 0.5,
    @SerialName("max_daily_loss_pct") val maxDailyLossPct: Double = 2.0,
    @SerialName("max_open_positions") val maxOpenPositions: Int = 3,
    @SerialName("max_positions_per_symbol") val maxPositionsPerSymbol: Int = 1,
    @SerialName("min_consensus") val minConsensus: Double = 0.38,
    @SerialName("min_agreeing_agents") val minAgreeingAgents: Int = 3,
    @SerialName("max_spread_to_vol") val maxSpreadToVol: Double = 2.2,
    @SerialName("cooldown_seconds") val cooldownSeconds: Int = 15,
    @SerialName("max_trades_per_hour") val maxTradesPerHour: Int = 60,
    @SerialName("target_cycle_ms") val targetCycleMs: Double = 9.0,
    @SerialName("trailing_enabled") val trailingEnabled: Boolean = true,
    @SerialName("partial_tp_enabled") val partialTpEnabled: Boolean = true,
    @SerialName("breakeven_r") val breakevenR: Double = 0.55,
    @SerialName("trail_start_r") val trailStartR: Double = 0.8,
    @SerialName("trail_lock_ratio") val trailLockRatio: Double = 0.45,
    @SerialName("partial_tp_r") val partialTpR: Double = 1.0,
    @SerialName("partial_tp_fraction") val partialTpFraction: Double = 0.5,
    @SerialName("time_stop_seconds") val timeStopSeconds: Int = 900,
    @SerialName("slippage_points") val slippagePoints: Int = 20,
)

@Serializable
data class EquityPointDto(val ts: String = "", val equity: Double = 0.0)

@Serializable
data class LearningEventDto(
    val id: Int = 0,
    val ts: String = "",
    @SerialName("trade_id") val tradeId: Int? = null,
    val agent: String = "",
    val symbol: String = "",
    val outcome: Double = 0.0,
    @SerialName("weight_before") val weightBefore: Double = 0.0,
    @SerialName("weight_after") val weightAfter: Double = 0.0,
    val pnl: Double = 0.0,
    val note: String = "",
)

@Serializable
data class ProviderDto(
    val id: String = "",
    val name: String = "",
    val region: String = "",
    val servers: List<String> = emptyList(),
)

@Serializable
data class ConnectRequest(
    @SerialName("provider_id") val providerId: String,
    @SerialName("provider_name") val providerName: String,
    val login: String,
    val password: String,
    val server: String,
)

@Serializable
data class ArmRequest(val armed: Boolean, val flatten: Boolean = false)

@Serializable
data class TradeDto(
    val id: Int = 0,
    @SerialName("broker_position_id") val brokerPositionId: String = "",
    @SerialName("client_id") val clientId: String = "",
    val symbol: String = "",
    val side: String = "BUY",
    val volume: Double = 0.0,
    @SerialName("risk_amount") val riskAmount: Double = 0.0,
    @SerialName("entry_price") val entryPrice: Double = 0.0,
    @SerialName("exit_price") val exitPrice: Double? = null,
    @SerialName("stop_loss") val stopLoss: Double? = null,
    @SerialName("take_profit") val takeProfit: Double? = null,
    @SerialName("opened_at") val openedAt: String = "",
    @SerialName("closed_at") val closedAt: String? = null,
    val pnl: Double = 0.0,
    @SerialName("pnl_source") val pnlSource: String = "",
    val strategy: String = "",
    @SerialName("strategy_version") val strategyVersion: Int = 1,
    val status: String = "open",
    @SerialName("close_reason") val closeReason: String? = null,
    val votes: List<VoteDto> = emptyList(),
    val decision: JsonElement? = null,
    @SerialName("peak_favorable") val peakFavorable: Double = 0.0,
    @SerialName("partial_pnl") val partialPnl: Double = 0.0,
    @SerialName("partial_volume") val partialVolume: Double = 0.0,
    val events: List<EventDto> = emptyList(),
)

@Serializable
data class TradesResponse(val items: List<TradeDto> = emptyList(), val stats: TradeStatsDto = TradeStatsDto())

@Serializable
data class HealthDto(
    val ok: Boolean = false,
    val version: String = "",
    val mode: String = "LIVE_ONLY",
    @SerialName("connector_ready") val connectorReady: Boolean = false,
    @SerialName("connector_error") val connectorError: String? = null,
    val state: String = "UNPAIRED",
)
