"use client";
import { signupSource } from "./lib/signup-source";
import { normalizeReferralCode, savedReferralCode, saveReferralCode } from "./lib/referral-code";

import PublicLinks from "./components/PublicLinks";
import PublicDiscovery, { PublicNavigation } from "./components/PublicDiscovery";
import PublicFeatureVisual from "./components/PublicFeatureVisual";
import discoveryStyles from "./components/PublicDiscovery.module.css";
import Brand from "./components/Brand";
import SocialLinks from "./components/SocialLinks";
import { WorkspaceButton, WorkspaceBadge, WorkspaceNotice } from "./components/WorkspaceUI";
import ResearchHome from "./components/ResearchHome";

import PriceHistoryChart from "./components/PriceHistoryChart";

import { GoogleSignInLink } from "./components/GoogleSignInLink";
import HomeRecommendation from "./components/HomeRecommendation";
import Notifications from "./components/Notifications";
import { recordProductActivity } from "./lib/product-activity";

import { financialValue } from "./lib/financial-units";
import PricingNotice, { PortfolioPricingNotice, priceSourceLabel } from "./components/PricingNotice";

import { EMAIL_GUIDANCE } from "./lib/email-guidance";

import { FormEvent, useEffect, useMemo, useRef, useState } from "react";
import { Client, IMessage } from "@stomp/stompjs";
import {
  FirstTradeCoach,
  OnboardingJourney,
  type OnboardingState,
} from "./components/OnboardingJourney";
import FeatureJourney, { type JourneyState } from "./components/FeatureJourney";
import FinwizTradeFeedback, { type FinwizPortfolioFeedback } from "./components/FinwizTradeFeedback";

import { marketAccount } from "./lib/portfolio-selection";
import { readStockOrder, stockHref } from "./lib/stock-links";

const API_URL = process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080";
const MARKET_WS_URL = `${API_URL.replace(/\/$/, "").replace(/^http/, "ws")}/ws/market`;

const HOME_FAQ = [
  {
    question: "What is paper trading?",
    answer: "Paper trading is the practice of making simulated market decisions with virtual money. It can help you learn how orders and portfolios work without placing real brokerage orders.",
  },
  {
    question: "Can I practise Indian and US stocks on StoxSim?",
    answer: "Yes. StoxSim provides separate virtual portfolios for Indian and US markets, with market-specific currencies, sessions and available instruments.",
  },
  {
    question: "Does StoxSim use real money?",
    answer: "No. StoxSim is an educational simulator. It does not accept deposits, hold securities or send orders to a stock exchange or brokerage account.",
  },
];

const HOME_FAQ_STRUCTURED_DATA = {
  "@context": "https://schema.org",
  "@type": "FAQPage",
  mainEntity: HOME_FAQ.map(({ question, answer }) => ({
    "@type": "Question",
    name: question,
    acceptedAnswer: { "@type": "Answer", text: answer },
  })),
};

type MarketRegion = "INDIA" | "UNITED_STATES";
type CurrencyCode = "INR" | "USD";
type OrderSide = "BUY" | "SELL";
type OrderType = "MARKET" | "LIMIT";
type MarketDataStatus = "LIVE" | "CLOSED" | "STALE" | "UNAVAILABLE";
import { chartRanges, rangeLabel, chartQuery, intervalLabel, visibleCandles, type ChartRange } from "./lib/chart-ranges";
type FinancialPeriod = "quarterly" | "yearly";
type AccountKind = "STANDARD" | "SANDBOX" | "REWARD";
type SubscriptionPlan = "FREE" | "PLUS" | "PRO";

interface Account {
  id: string;
  marketRegion: MarketRegion;
  accountKind: AccountKind;
  sandboxPlan?: SubscriptionPlan;
  sandboxSlot: number;
  accountLabel: string;
  currency: string;
  startingCapital: number;
  availableCash: number;
  blockedCash: number;
  realizedProfitLoss: number;
  active: boolean;
  leaderboardEligible: boolean;
}

interface User {
  id: string;
  email: string;
  displayName: string;
  emailVerified: boolean;
  accounts: Account[];
}

interface AuthResponse {
  accessToken: string;
  expiresInSeconds: number;
  user: User;
}

interface MarketStatus {
  exchange: string;
  phase: string;
  timezone: string;
  currentTime: string;
  nextTransition: string;
  orderDate: string;
}

interface IndexQuote {
  code: string;
  label: string;
  exchange: string;
  instrumentKey: string;
  value?: number;
  change?: number;
  changePercent?: number;
  previousClose?: number;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  exchangeTimestamp?: string;
}

interface Position {
  holdingId: string;
  exchange: string;
  symbol: string;
  name: string;
  quantity: number;
  blockedQuantity: number;
  averagePrice: number;
  currentPrice: number;
  investedValue: number;
  marketValue: number;
  unrealizedProfitLoss: number;
  returnPercent: number;
  pricingSource?: string;
  pricingStatus: MarketDataStatus;
  priceTimestamp?: string;
}

interface Portfolio {
  marketRegion: MarketRegion;
  currency: string;
  startingCapital: number;
  availableCash: number;
  blockedCash: number;
  investedValue: number;
  marketValue: number;
  realizedProfitLoss: number;
  unrealizedProfitLoss: number;
  totalProfitLoss: number;
  totalAccountValue: number;
  totalReturnPercent: number;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  valuedAt: string;
  holdings: Position[];
}

interface Instrument {
  id: string;
  provider: string;
  instrumentKey: string;
  marketRegion: MarketRegion;
  tradingSymbol: string;
  name: string;
  exchange: string;
  instrumentType: string;
  currency: string;
  tickSize: number;
}

interface Quote {
  symbol: string;
  exchange: string;
  lastPrice: number;
  bid?: number;
  ask?: number;
  open?: number;
  high?: number;
  low?: number;
  previousClose?: number;
  volume?: number;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  exchangeTimestamp?: string;
}

interface WatchlistItem {
  itemId: string;
  instrumentId: string;
  provider: string;
  instrumentKey: string;
  marketRegion: MarketRegion;
  exchange: string;
  symbol: string;
  name: string;
  instrumentType: string;
  currency: string;
  tickSize: number;
  lastPrice?: number;
  change?: number;
  changePercent?: number;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  exchangeTimestamp?: string;
  addedAt: string;
}

interface Watchlist {
  id: string;
  name: string;
  items: WatchlistItem[];
}

interface MarketQuoteMessage {
  pricingSource?: string;
  instrumentKey: string;
  marketRegion: MarketRegion;
  lastPrice?: number;
  bid?: number;
  ask?: number;
  open?: number;
  high?: number;
  low?: number;
  previousClose?: number;
  volume?: number;
  exchangeTimestamp?: string;
}

interface MarketMover {
  instrumentKey: string;
  symbol: string;
  name: string;
  exchange: string;
  lastPrice: number;
  change: number;
  changePercent: number;
  volume?: number;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  priceTimestamp?: string;
}

interface MarketMovers {
  universe: string;
  generatedAt?: string;
  pricingSource?: string;
  dataStatus: MarketDataStatus;
  gainers: MarketMover[];
  losers: MarketMover[];
}

type StreamStatus = "CONNECTING" | "LIVE" | "RECONNECTING" | "OFFLINE";

interface Candle {
  timestamp: string;
  open: number;
  high: number;
  low: number;
  close: number;
  volume?: number;
}

interface CandleSeries {
  symbol: string;
  interval: string;
  from: string;
  to: string;
  candles: Candle[];
}

interface CompanyProfile {
  description?: string;
  sector?: string;
  sectorMarketCapInrCrore?: number;
  sectorMarketCapInrFormatted?: string;
}

interface FundamentalRatio {
  name: string;
  companyValue?: string;
  sectorValue?: string;
}

interface FinancialHistoryPoint {
  period: string;
  value: number;
  change?: string;
}

interface FinancialMetric {
  category: string;
  history: FinancialHistoryPoint[];
}

interface FinancialPerformance {
  statementType?: string;
  timePeriod?: string;
  unitsIn?: string;
  metrics: FinancialMetric[];
}

interface StockInsights {
  provider: string;
  symbol: string;
  isin?: string;
  asOf: string;
  status: "AVAILABLE" | "PARTIAL" | "UNAVAILABLE";
  profile?: CompanyProfile;
  ratios: FundamentalRatio[];
  financials?: FinancialPerformance;
  message?: string;
}

interface ChargeBreakdown {
  scheduleVersion: string;
  simulated: boolean;
  turnover: number;
  brokerage: number;
  stt: number;
  exchangeCharges: number;
  gst: number;
  sebiCharges: number;
  stampDuty: number;
  dpCharges: number;
  totalCharges: number;
}

interface PaperOrder {
  id: string;
  symbol: string;
  side: OrderSide;
  orderType: OrderType;
  status: string;
  quantity: number;
  limitPrice?: number;
  executionPrice?: number;
  reservedCash: number;
  rejectionReason?: string;
  createdAt: string;
  finwizFeedback?: FinwizPortfolioFeedback;
}

interface Trade {
  id: string;
  symbol: string;
  side: OrderSide;
  quantity: number;
  price: number;
  grossValue: number;
  charges: number;
  netCashEffect: number;
  chargeScheduleVersion: string;
  chargesSimulated: boolean;
  executedAt: string;
}

class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly requestId?: string,
  ) {
    super(message);
  }
}

async function rawRequest<T>(path: string, options: RequestInit = {}, token?: string): Promise<T> {
  const response = await fetch(`${API_URL}${path}`, {
    credentials: "include",
    ...options,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...options.headers,
    },
  });
  if (!response.ok) {
    const payload = await response.json().catch(() => null);
    const requestId = response.headers.get("X-Request-ID") ?? undefined;
    const message = payload?.message ?? `Request failed with status ${response.status}`;
    const actionableMessage = response.status >= 500 && requestId
      ? `${message} Request ID: ${requestId}`
      : message;
    throw new ApiError(actionableMessage, response.status, requestId);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

const money = (value?: number, currency: CurrencyCode = "INR") =>
  new Intl.NumberFormat(currency === "INR" ? "en-IN" : "en-US", {
    style: "currency",
    currency,
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value ?? 0);

const moneyOrDash = (value?: number, currency: CurrencyCode = "INR") =>
  value == null || !Number.isFinite(value) ? "—" : money(value, currency);

const inr = (value?: number) => money(value, "INR");
const inrOrDash = (value?: number) => moneyOrDash(value, "INR");

const number = (value?: number) =>
  new Intl.NumberFormat("en-IN", { maximumFractionDigits: 2 }).format(value ?? 0);

const compactNumber = (value?: number) =>
  value == null || !Number.isFinite(value)
    ? "—"
    : new Intl.NumberFormat("en-IN", { notation: "compact", maximumFractionDigits: 2 }).format(value);

const crore = (value?: number) =>
  value == null || !Number.isFinite(value)
    ? "—"
    : `₹${new Intl.NumberFormat("en-IN", { maximumFractionDigits: 2 }).format(value)} Cr`;

const dateTime = (value?: string) =>
  value
    ? new Intl.DateTimeFormat("en-IN", {
        day: "2-digit",
        month: "short",
        hour: "2-digit",
        minute: "2-digit",
      }).format(new Date(value))
    : "—";

const phaseLabel = (phase?: string) =>
  ({
    REGULAR: "Market open",
    PRE_MARKET: "Pre-market",
    PRE_OPEN_ORDER_ENTRY: "Pre-open orders",
    PRE_OPEN_MATCHING: "Pre-open matching",
    PRE_OPEN_BUFFER: "Opening buffer",
    AFTER_HOURS: "After-hours",
    AFTER_MARKET: "Market closed",
    HOLIDAY: "Market holiday",
    CALENDAR_UNAVAILABLE: "Schedule unavailable",
    CLOSING_AUCTION: "Closing auction — matching paused",
  })[phase ?? ""] ?? "Checking market";

export default function Home() {
  const [session, setSession] = useState<AuthResponse | null>(null);
  const sessionRef = useRef<AuthResponse | null>(null);
  const refreshPromiseRef = useRef<Promise<AuthResponse> | null>(null);
  const [referralCode, setReferralCode] = useState<string>();
  useEffect(() => {
    signupSource();
    const url = new URL(window.location.href);
    if (url.searchParams.has("ref")) {
      const code = normalizeReferralCode(url.searchParams.get("ref"));
      if (code && !sessionStorage.getItem("stoxsim-session")) saveReferralCode(code);
      url.searchParams.delete("ref");
      window.history.replaceState(window.history.state, "", url);
    }
    setReferralCode(savedReferralCode());
  }, []);
  const [authMode, setAuthMode] = useState<"login" | "register">("register");
  const [authForm, setAuthForm] = useState({
    displayName: "",
    email: "",
    password: "",
    termsAccepted: false,
  });
  const [marketRegion, setMarketRegion] = useState<MarketRegion>("INDIA");
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [activeAccountId, setActiveAccountId] = useState("");
  const [portfolio, setPortfolio] = useState<Portfolio | null>(null);
  const [market, setMarket] = useState<MarketStatus | null>(null);
  const [indices, setIndices] = useState<IndexQuote[]>([]);
  const [movers, setMovers] = useState<MarketMovers | null>(null);
  const [moverTab, setMoverTab] = useState<"gainers" | "losers">("gainers");
  const [watchlist, setWatchlist] = useState<Watchlist | null>(null);
  const [streamStatus, setStreamStatus] = useState<StreamStatus>("OFFLINE");
  const [orders, setOrders] = useState<PaperOrder[]>([]);
  const [trades, setTrades] = useState<Trade[]>([]);
  const [search, setSearch] = useState("");
  const [bseAvailable, setBseAvailable] = useState(false);
  const [bseStatus, setBseStatus] = useState("Checking BSE availability…");
  const [derivativesStatus, setDerivativesStatus] = useState("Checking availability…");
  const [derivativesAvailable, setDerivativesAvailable] = useState(false);
  const [exchangeFilter, setExchangeFilter] = useState<"ALL" | "NSE" | "BSE">("ALL");
  const [results, setResults] = useState<Instrument[]>([]);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchLoading, setSearchLoading] = useState(false);
  const [searchError, setSearchError] = useState("");
  const [searchRetry, setSearchRetry] = useState(0);
  const searchGeneration = useRef(0);
  const [selected, setSelected] = useState<Instrument | null>(null);
  const [quote, setQuote] = useState<Quote | null>(null);
  const [candles, setCandles] = useState<Candle[]>([]);
  const [yearCandles, setYearCandles] = useState<Candle[]>([]);
  const candleGeneration = useRef(0);
  const [chartRange, setChartRange] = useState<ChartRange>(12);
  const [chartLoading, setChartLoading] = useState(false);
  const [chartError, setChartError] = useState("");
  const [stockInsights, setStockInsights] = useState<StockInsights | null>(null);
  const [financialPeriod, setFinancialPeriod] = useState<FinancialPeriod>("quarterly");
  const [insightsLoading, setInsightsLoading] = useState(false);
  const [side, setSide] = useState<OrderSide>("BUY");
  const [orderType, setOrderType] = useState<OrderType>("MARKET");
  const [quantity, setQuantity] = useState("1");
  const [limitPrice, setLimitPrice] = useState("");
  const [chargeEstimate, setChargeEstimate] = useState<ChargeBreakdown | null>(null);
  const [loading, setLoading] = useState(false);
  const [working, setWorking] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [onboarding, setOnboarding] = useState<OnboardingState | null>(null);
  const [tradeFeedback, setTradeFeedback] = useState<FinwizPortfolioFeedback | null>(null);
  const selectedRef = useRef<Instrument | null>(null);
  const quoteRequestRef = useRef<AbortController | null>(null);

  const token = session?.accessToken;
  const primaryExchange = marketRegion === "INDIA" ? "NSE" : "NASDAQ";
  const activeCurrency: CurrencyCode = marketRegion === "INDIA" ? "INR" : "USD";
  const activeAccount = useMemo(
    () => accounts.find((account) => account.id === activeAccountId),
    [accounts, activeAccountId],
  );
  const bseOrderBlocked = selected?.exchange === "BSE" && (!bseAvailable || quote?.pricingSource !== "EXTERNAL");
  const standardAccount = activeAccount?.accountKind === "STANDARD";
  const rewardAccount = activeAccount?.accountKind === "REWARD";
  const marketName = marketRegion === "INDIA" ? "India" : "USA";
  const displayMoney = (value?: number) => money(value, activeCurrency);
  const displayMoneyOrDash = (value?: number) => moneyOrDash(value, activeCurrency);
  const openOrders = useMemo(() => orders.filter((order) => order.status === "OPEN"), [orders]);
  const visibleWatchlistItems = useMemo(
    () => (watchlist?.items ?? []).filter((item) => item.marketRegion === marketRegion),
    [watchlist, marketRegion],
  );
  const watchedItem = useMemo(
    () => visibleWatchlistItems.find((item) => item.instrumentId === selected?.id),
    [visibleWatchlistItems, selected],
  );
  const displayedIndices = useMemo<IndexQuote[]>(
    () => indices.length ? indices : Array.from({ length: 6 }, (_, index) => ({
      code: `loading-${index}`,
      label: "Loading index",
      exchange: "",
      instrumentKey: "",
      dataStatus: "UNAVAILABLE",
    })),
    [indices],
  );
  const visibleMovers = movers?.[moverTab] ?? [];
  const marketDataStatus: "LIVE" | "CLOSED" = market?.phase === "REGULAR" ? "LIVE" : "CLOSED";

  useEffect(() => {
    const saved = window.sessionStorage.getItem("stoxsim-session");
    if (saved) {
      try {
        const restored = JSON.parse(saved) as AuthResponse;
        sessionRef.current = restored;
        setSession(restored);
        return;
      } catch {
        window.sessionStorage.removeItem("stoxsim-session");
      }
    }

    void rawRequest<AuthResponse>("/api/v1/auth/refresh", {
      method: "POST",
    }).then(persistSession).catch(() => undefined);
  }, []);

  useEffect(() => {
    selectedRef.current = selected;
  }, [selected]);

  useEffect(() => {
    if (!token) return;
    let active = true;
    void authorizedRequest<Account[]>("/api/v1/accounts", {}, token)
      .then((ownedAccounts) => {
        if (!active) return;
        setAccounts(ownedAccounts);
        const savedId = window.sessionStorage.getItem("stoxsim-active-account");
        const intent = readStockOrder(window.location.search);
        const saved = ownedAccounts.find(a => a.id === savedId);
        const preferred = intent && saved?.active && saved.marketRegion === intent.marketRegion ? saved
          : marketAccount(ownedAccounts, intent?.marketRegion ?? saved?.marketRegion ?? "INDIA") ?? ownedAccounts[0];
        if (preferred) selectAccount(preferred.id, ownedAccounts);
      })
      .catch((cause) => {
        if (active) setError(cause instanceof Error ? cause.message : "Portfolio accounts could not be loaded");
      });
    return () => { active = false; };
  }, [token]);

  useEffect(() => {
    if (!token || !activeAccount) return;
    const intent = readStockOrder(window.location.search);
    if (!intent) return;
    if (!activeAccount.active || activeAccount.marketRegion !== intent.marketRegion) {
      setError("A virtual account for this listing's market is unavailable.");
      return;
    }
    const controller = new AbortController();
    const clearIntent = () => {
      const url = new URL(window.location.href);
      for (const key of ["exchange", "symbol", "side"]) url.searchParams.delete(key);
      window.history.replaceState(window.history.state, "", url);
    };
    void authorizedRequest<Instrument>(
      `/api/v1/instruments/${intent.marketRegion}/${intent.exchange}/${encodeURIComponent(intent.symbol)}`,
      { signal: controller.signal },
    ).then(instrument => {
      if (controller.signal.aborted || selectedRef.current) return;
      if (instrument.marketRegion !== intent.marketRegion || instrument.exchange !== intent.exchange
          || instrument.tradingSymbol !== intent.symbol || !["EQUITY", "ETF"].includes(instrument.instrumentType)) {
        throw new Error("This listing is unavailable for virtual orders.");
      }
      clearIntent();
      setSide(intent.side);
      void chooseInstrument(instrument).then(() => {
        document.getElementById("paper-order-ticket")?.focus();
      });
    }).catch(cause => {
      if (controller.signal.aborted) return;
      clearIntent();
      setError(cause instanceof Error ? cause.message : "Could not open the practice order ticket.");
    });
    return () => controller.abort();
  }, [token, activeAccount]);

  useEffect(() => {
    if (!token || !activeAccount) return;
    void loadDashboard(token, activeAccount);
  }, [token, activeAccountId, accounts]);

  useEffect(() => {
    if (!token) {
      setStreamStatus("OFFLINE");
      return;
    }

    let active = true;
    let connectedOnce = false;
    const client = new Client({
      brokerURL: MARKET_WS_URL,
      reconnectDelay: 5_000,
      heartbeatIncoming: 10_000,
      heartbeatOutgoing: 10_000,
      connectHeaders: { Authorization: `Bearer ${token}` },
      beforeConnect: () => {
        if (active) setStreamStatus(connectedOnce ? "RECONNECTING" : "CONNECTING");
      },
      onConnect: () => {
        if (!active) return;
        connectedOnce = true;
        setStreamStatus("LIVE");
        client.subscribe("/topic/market/quotes", (message: IMessage) => {
          try {
            applyMarketTick(JSON.parse(message.body) as MarketQuoteMessage);
          } catch {
            // Ignore malformed provider frames and keep the last valid prices.
          }
        });
        void loadIndices();
        void loadWatchlist();
      },
      onStompError: () => active && setStreamStatus("RECONNECTING"),
      onWebSocketError: () => active && setStreamStatus("RECONNECTING"),
      onWebSocketClose: () => active && setStreamStatus(connectedOnce ? "RECONNECTING" : "OFFLINE"),
    });

    setStreamStatus("CONNECTING");
    client.activate();
    return () => {
      active = false;
      setStreamStatus("OFFLINE");
      void client.deactivate();
    };
  }, [token, marketRegion]);

  useEffect(() => {
    if (!token) return;
    const timer = window.setInterval(() => {
      void loadMarketOverview();
    }, 60_000);
    return () => window.clearInterval(timer);
  }, [token, marketRegion]);

  useEffect(() => {
    if (!token || !selected) {
      setCandles([]);
      setYearCandles([]);
      return;
    }
    void loadCandles(selected, chartRange);
  }, [token, selected, chartRange]);

  useEffect(() => {
    if (!token || !selected) {
      setStockInsights(null);
      return;
    }
    void loadStockInsights(selected, financialPeriod);
  }, [token, selected, financialPeriod]);

  useEffect(() => {
    if (!token || !quote) {
      setChargeEstimate(null);
      return;
    }
    const units = Number(quantity);
    const referencePrice = orderType === "LIMIT" ? Number(limitPrice) : quote.lastPrice;
    if (!Number.isFinite(units) || units <= 0 || !Number.isFinite(referencePrice) || referencePrice <= 0) {
      setChargeEstimate(null);
      return;
    }
    const turnover = units * referencePrice;
    const timer = window.setTimeout(() => {
      authorizedRequest<ChargeBreakdown>(
        `/api/v1/trading/charges/estimate?side=${side}&exchange=${selected?.exchange ?? primaryExchange}&turnover=${turnover}`,
        {},
      ).then(setChargeEstimate).catch(() => setChargeEstimate(null));
    }, 250);
    return () => window.clearTimeout(timer);
  }, [token, quote, quantity, limitPrice, orderType, side, selected?.exchange, primaryExchange]);

  function persistSession(next: AuthResponse | null) {
    if (sessionRef.current?.user.id !== next?.user.id) {
      cancelQuoteRequest();
      selectedRef.current = null;
      setSelected(null);
      setQuote(null);
    }
    sessionRef.current = next;
    setSession(next);
    if (next) {
      saveReferralCode();
      setReferralCode(undefined);
      window.sessionStorage.setItem("stoxsim-session", JSON.stringify(next));
    } else {
      window.sessionStorage.removeItem("stoxsim-session");
    }
  }

  async function rotateSession(): Promise<AuthResponse> {
    if (refreshPromiseRef.current) return refreshPromiseRef.current;
    const active = sessionRef.current;
    if (!active) throw new ApiError("Your session has expired", 401);

    refreshPromiseRef.current = rawRequest<AuthResponse>("/api/v1/auth/refresh", {
      method: "POST",
      credentials: "include",
    }).then((next) => {
      persistSession(next);
      return next;
    }).catch((cause) => {
      persistSession(null);
      throw cause;
    }).finally(() => {
      refreshPromiseRef.current = null;
    });
    return refreshPromiseRef.current;
  }

  async function authorizedRequest<T>(
    path: string,
    options: RequestInit = {},
    accessToken?: string,
  ): Promise<T> {
    const activeToken = accessToken ?? sessionRef.current?.accessToken;
    if (!activeToken) throw new ApiError("Please sign in to continue", 401);
    try {
      return await rawRequest<T>(path, options, activeToken);
    } catch (cause) {
      if (!(cause instanceof ApiError) || cause.status !== 401) throw cause;
      const latest = sessionRef.current;
      if (latest && latest.accessToken !== activeToken) {
        return rawRequest<T>(path, options, latest.accessToken);
      }
      const refreshed = await rotateSession();
      return rawRequest<T>(path, options, refreshed.accessToken);
    }
  }

  async function loadDashboard(
    accessToken: string,
    account: Account,
  ) {
    const region = account.marketRegion;
    const accountPath = `/api/v1/accounts/${account.id}`;
    setLoading(true);
    setError("");
    const exchange = region === "INDIA" ? "NSE" : "NASDAQ";

    void authorizedRequest<MarketStatus>(`/api/v1/market/status?exchange=${exchange}`, {}, accessToken).then(setMarket).catch(() => undefined);
    void authorizedRequest<PaperOrder[]>(`${accountPath}/orders`, {}, accessToken).then(setOrders).catch(() => undefined);
    void authorizedRequest<Trade[]>(`${accountPath}/trades`, {}, accessToken).then(setTrades).catch(() => undefined);
    void authorizedRequest<IndexQuote[]>(`/api/v1/market/indices?marketRegion=${region}`, {}, accessToken).then(setIndices).catch(() => undefined);
    void authorizedRequest<Watchlist>("/api/v1/watchlists/default", {}, accessToken).then(setWatchlist).catch(() => undefined);
    void authorizedRequest<MarketMovers>(`/api/v1/market/movers?marketRegion=${region}`, {}, accessToken).then(setMovers).catch(() => undefined);
    void authorizedRequest<OnboardingState>("/api/v1/onboarding", {}, accessToken).then(setOnboarding).catch(() => undefined);

    try {
      setPortfolio(await authorizedRequest<Portfolio>(`${accountPath}/portfolio`, {}, accessToken));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load your portfolio");
    } finally {
      setLoading(false);
    }
  }

  async function loadIndices() {
    try {
      setIndices(await authorizedRequest<IndexQuote[]>(`/api/v1/market/indices?marketRegion=${marketRegion}`));
    } catch {
      // Preserve the last successful values; each card already carries freshness metadata.
    }
  }

  async function loadMarketOverview() {
    try {
      const [nextMarket, nextIndices, nextMovers] = await Promise.all([
        authorizedRequest<MarketStatus>(`/api/v1/market/status?exchange=${primaryExchange}`),
        authorizedRequest<IndexQuote[]>(`/api/v1/market/indices?marketRegion=${marketRegion}`),
        authorizedRequest<MarketMovers>(`/api/v1/market/movers?marketRegion=${marketRegion}`),
      ]);
      setMarket(nextMarket);
      setIndices(nextIndices);
      setMovers(nextMovers);
    } catch {
      // Keep the last verified snapshot visible while connectivity recovers.
    }
  }

  async function loadWatchlist() {
    try {
      setWatchlist(await authorizedRequest<Watchlist>("/api/v1/watchlists/default"));
    } catch {
      // Preserve the saved watchlist while the connection or token recovers.
    }
  }

  function applyMarketTick(message: MarketQuoteMessage) {
    if (message.marketRegion !== marketRegion || message.lastPrice == null) return;
    const change = message.previousClose == null ? undefined : message.lastPrice - message.previousClose;
    const changePercent = change == null || !message.previousClose
      ? undefined
      : (change / message.previousClose) * 100;

    setIndices((current) => current.map((index) => index.instrumentKey !== message.instrumentKey ? index : {
      ...index,
      value: message.lastPrice,
      previousClose: message.previousClose,
      change,
      changePercent,
      dataStatus: "LIVE",
        pricingSource: message.pricingSource ?? "UNKNOWN",
      exchangeTimestamp: message.exchangeTimestamp,
    }));

    setWatchlist((current) => current ? {
      ...current,
      items: current.items.map((item) => item.instrumentKey !== message.instrumentKey ? item : {
        ...item,
        lastPrice: message.lastPrice,
        change,
        changePercent,
        dataStatus: "LIVE",
        pricingSource: message.pricingSource ?? "UNKNOWN",
        exchangeTimestamp: message.exchangeTimestamp,
      }),
    } : current);

    if (selectedRef.current?.instrumentKey === message.instrumentKey) {
      setQuote((current) => current ? {
        ...current,
        lastPrice: message.lastPrice!,
        bid: message.bid ?? current.bid,
        ask: message.ask ?? current.ask,
        open: message.open ?? current.open,
        high: message.high ?? current.high,
        low: message.low ?? current.low,
        previousClose: message.previousClose ?? current.previousClose,
        volume: message.volume ?? current.volume,
        dataStatus: "LIVE",
        pricingSource: message.pricingSource ?? "UNKNOWN",
        exchangeTimestamp: message.exchangeTimestamp ?? current.exchangeTimestamp,
      } : current);
    }
  }

  async function loadCandles(instrument: Instrument, range: ChartRange) {
    const generation = ++candleGeneration.current;
    setChartLoading(true);
    setChartError("");
    try {
      const series = await authorizedRequest<CandleSeries>(
        `/api/v1/instruments/${instrument.marketRegion}/${instrument.exchange}/${encodeURIComponent(instrument.tradingSymbol)}/candles?${chartQuery(range, instrument.exchange)}`,
      );
      if (selectedRef.current?.id !== instrument.id || generation !== candleGeneration.current) return;
      setCandles(visibleCandles(series.candles ?? [], range, instrument.exchange));
      if (range === 12) setYearCandles(series.candles);
    } catch (cause) {
      if (selectedRef.current?.id !== instrument.id || generation !== candleGeneration.current) return;
      setCandles([]);
      setChartError(cause instanceof Error ? cause.message : "Historical prices are unavailable");
    } finally {
      if (selectedRef.current?.id === instrument.id && generation === candleGeneration.current) setChartLoading(false);
    }
  }

  async function loadStockInsights(
    instrument: Instrument,
    period: FinancialPeriod,
  ) {
    setInsightsLoading(true);
    try {
      const response = await authorizedRequest<StockInsights>(
        `/api/v1/instruments/${instrument.marketRegion}/${instrument.exchange}/${encodeURIComponent(instrument.tradingSymbol)}/insights?timePeriod=${period}`,
      );
      if (selectedRef.current?.id === instrument.id) setStockInsights(response);
    } catch {
      if (selectedRef.current?.id === instrument.id) setStockInsights(null);
    } finally {
      if (selectedRef.current?.id === instrument.id) setInsightsLoading(false);
    }
  }

  async function submitAuth(event: FormEvent) {
    event.preventDefault();
    setWorking(true);
    setError("");
    try {
      const path = authMode === "register" ? "/api/v1/auth/register" : "/api/v1/auth/login";
      const body = authMode === "register" ? { ...authForm, signupSource: signupSource(), referralCode } : { email: authForm.email, password: authForm.password };
      const authenticated = await rawRequest<AuthResponse>(path, {
        method: "POST",
        body: JSON.stringify(body),
      });
      persistSession(authenticated);
      if (authMode === "register") setNotice("Account created. Verify your email address. " + EMAIL_GUIDANCE);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Authentication failed");
    } finally {
      setWorking(false);
    }
  }

  function updateSearch(value: string) {
    searchGeneration.current++;
    setSearch(value.slice(0, 100));
    setResults([]);
    setSearchError("");
    setSearchLoading(value.trim().length >= 2);
    setSearchOpen(true);
  }

  function searchInstruments(event: FormEvent) {
    event.preventDefault();
    searchGeneration.current++;
    setSearchOpen(true);
    setSearchRetry(value => value + 1);
  }

  useEffect(() => {
    if (!token) return;
    const controller = new AbortController();
    void authorizedRequest<string[]>("/api/v1/instruments/cash-exchanges", { signal: controller.signal })
      .then(exchanges => { if (!controller.signal.aborted) { const available = Array.isArray(exchanges) && exchanges.includes("BSE"); setBseAvailable(available); setBseStatus(available ? "NSE and BSE listings are available." : "BSE listings are not enabled on this server yet."); if (!available) setExchangeFilter("ALL"); } })
      .catch(() => { if (!controller.signal.aborted) { setBseAvailable(false); setBseStatus("BSE availability could not be checked. NSE search remains available."); setExchangeFilter("ALL"); } });
    void authorizedRequest<{ enabled: boolean }>("/api/v1/derivatives/capability", { signal: controller.signal })
      .then(value => { if (!controller.signal.aborted) { setDerivativesAvailable(value?.enabled === true); setDerivativesStatus(value?.enabled === true ? "Virtual trading available" : "Virtual trading is not enabled on this server yet."); } })
      .catch(() => { if (!controller.signal.aborted) { setDerivativesAvailable(false); setDerivativesStatus("Availability could not be checked. Open the workspace to retry."); } });
    return () => controller.abort();
  }, [token]);

  useEffect(() => {
    setResults([]);
    setSearchError("");
    const query = search.trim();
    if (!token || !searchOpen || query.length < 2) { setSearchLoading(false); return; }
    const generation = searchGeneration.current;
    const controller = new AbortController();
    let active = true;
    setSearchLoading(true);
    const timer = window.setTimeout(async () => {
      try {
        const indiaExchanges = bseAvailable ? ["NSE", "BSE"] : ["NSE"];
        const filter = marketRegion === "INDIA" && bseAvailable
          ? exchangeFilter === "ALL" ? "&includeBse=true" : `&exchange=${exchangeFilter}`
          : "";
        const found = await authorizedRequest<Instrument[]>(
          `/api/v1/instruments/search?marketRegion=${marketRegion}&q=${encodeURIComponent(query)}${filter}`,
          { signal: controller.signal },
        );
        if (!active || generation !== searchGeneration.current) return;
        const exchanges = marketRegion === "INDIA" ? indiaExchanges : ["NASDAQ", "NYSE", "NYSE_ARCA", "AMEX", "CBOE"];
        setResults(found.filter(item => item.marketRegion === marketRegion
          && (item.instrumentType === "EQUITY" || item.instrumentType === "ETF")
          && exchanges.includes(item.exchange)
          && (marketRegion !== "INDIA" || !bseAvailable || exchangeFilter === "ALL" || item.exchange === exchangeFilter)).slice(0, 8));
      } catch (cause) {
        if (active && generation === searchGeneration.current) setSearchError(cause instanceof Error ? cause.message : "Search unavailable. Please try again.");
      } finally {
        if (active && generation === searchGeneration.current) setSearchLoading(false);
      }
    }, 300);
    return () => { active = false; window.clearTimeout(timer); controller.abort(); };
  }, [search, searchOpen, searchRetry, marketRegion, token, activeAccountId, bseAvailable, exchangeFilter]);

  function cancelQuoteRequest() {
    if (!quoteRequestRef.current) return;
    quoteRequestRef.current.abort();
    quoteRequestRef.current = null;
    setWorking(false);
  }

  async function chooseInstrument(instrument: Instrument) {
    if (!token) return;
    cancelQuoteRequest();
    const controller = new AbortController();
    quoteRequestRef.current = controller;
    const userId = sessionRef.current?.user.id;
    const isCurrent = () => quoteRequestRef.current === controller && !controller.signal.aborted
      && selectedRef.current === instrument && sessionRef.current?.user.id === userId;
    searchGeneration.current++;
    setSearchOpen(false);
    setSearchLoading(false);
    selectedRef.current = instrument;
    setSelected(instrument);
    setResults([]);
    setSearch(instrument.tradingSymbol);
    setQuote(null);
    setCandles([]);
    setYearCandles([]);
    setStockInsights(null);
    setChartRange(12);
    setFinancialPeriod("quarterly");
    setChartError("");
    setWorking(true);
    setError("");
    try {
      const nextQuote = await authorizedRequest<Quote>(
        `/api/v1/instruments/${instrument.marketRegion}/${instrument.exchange}/${encodeURIComponent(instrument.tradingSymbol)}/quote`,
        { signal: controller.signal },
      );
      if (!isCurrent()) return;
      setQuote(nextQuote);
      setLimitPrice(String(nextQuote.lastPrice));
      recordProductActivity("STOCK_OPENED");
    } catch (cause) {
      if (!isCurrent()) return;
      setQuote(null);
      setError(cause instanceof Error ? cause.message : "Quote unavailable");
    } finally {
      if (quoteRequestRef.current === controller) {
        quoteRequestRef.current = null;
        setWorking(false);
      }
    }
  }

  async function addSelectedToWatchlist() {
    if (!selected) return;
    setWorking(true);
    setError("");
    try {
      const next = await authorizedRequest<Watchlist>("/api/v1/watchlists/default/items", {
        method: "POST",
        body: JSON.stringify({
          marketRegion: selected.marketRegion,
          exchange: selected.exchange,
          symbol: selected.tradingSymbol,
        }),
      });
      setWatchlist(next);
      setNotice(`${selected.tradingSymbol} added to your watchlist.`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Stock could not be added to your watchlist");
    } finally {
      setWorking(false);
    }
  }

  async function removeWatchlistItem(item: WatchlistItem) {
    setWorking(true);
    setError("");
    try {
      const next = await authorizedRequest<Watchlist>(`/api/v1/watchlists/default/items/${item.itemId}`, {
        method: "DELETE",
      });
      setWatchlist(next);
      setNotice(`${item.symbol} removed from your watchlist.`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Stock could not be removed from your watchlist");
    } finally {
      setWorking(false);
    }
  }

  async function placeOrder(event: FormEvent) {
    event.preventDefault();
    if (!token || !selected || !quote || !activeAccount || !activeAccount.active || selected.marketRegion !== activeAccount.marketRegion || bseOrderBlocked) return;
    setWorking(true);
    setError("");
    setNotice("");
    try {
      const placedOrder = await authorizedRequest<PaperOrder>(
        `/api/v1/accounts/${activeAccount.id}/orders`,
        {
          method: "POST",
          headers: { "Idempotency-Key": crypto.randomUUID() },
          body: JSON.stringify({
            marketRegion,
            exchange: selected.exchange,
            symbol: selected.tradingSymbol,
            side,
            orderType,
            quantity: Number(quantity),
            limitPrice: orderType === "LIMIT" ? Number(limitPrice) : null,
          }),
        },
      );
      setTradeFeedback(placedOrder.finwizFeedback ?? null);
      const wasFirstOrder = standardAccount
        && Boolean(onboarding && !onboarding.firstOrderCompleted);
      const nextOnboarding = standardAccount
        ? await authorizedRequest<OnboardingState>("/api/v1/onboarding").catch(() => null)
        : null;
      if (nextOnboarding) setOnboarding(nextOnboarding);
      setNotice(placedOrder.finwizFeedback
        ? `${selected.tradingSymbol} executed. Finwiz portfolio feedback is ready below.`
        : wasFirstOrder && nextOnboarding?.firstOrderCompleted
        ? `First paper order submitted for ${selected.tradingSymbol}. Check its status below; the learning journey advances after execution.`
        : `${side === "BUY" ? "Buy" : "Sell"} order submitted for ${selected.tradingSymbol}.`);
      await linkSubmittedOrderToStrategy(placedOrder);
      await loadDashboard(token, activeAccount);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Order could not be submitted");
    } finally {
      setWorking(false);
    }
  }

  async function linkSubmittedOrderToStrategy(placedOrder: PaperOrder) {
    const url = new URL(window.location.href);
    const strategyId = url.searchParams.get("strategy");
    // This is optional navigation intent, never authorization. The API derives
    // identity from the session and checks ownership of both records on every call.
    if (strategyId === null) return;

    // Consume even invalid intent before linking: the order already exists and
    // a failed link must not make a later order reuse this strategy.
    url.searchParams.delete("strategy");
    window.history.replaceState(window.history.state, "", url);
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(strategyId)) {
      setNotice("Your practice order was submitted, but the strategy link is invalid. Do not submit again. Open Journal to link the existing order.");
      return;
    }

    try {
      await authorizedRequest(`/api/v1/reflections/${encodeURIComponent(strategyId)}/order`, {
        method: "POST", body: JSON.stringify({ orderId: placedOrder.id }),
      });
      setNotice(`Practice order ${placedOrder.status.toLowerCase()}. Linked to your strategy; open Journal to review it.`);
    } catch {
      setNotice("Your practice order was submitted, but its strategy link could not be saved. Do not submit again. Open Journal to link the existing order.");
    }
  }

  async function cancelOrder(orderId: string) {
    if (!token || !activeAccount) return;
    setWorking(true);
    setError("");
    try {
      await authorizedRequest<PaperOrder>(
        `/api/v1/accounts/${activeAccount.id}/orders/${orderId}`,
        { method: "DELETE" },
      );
      setNotice("Order cancelled and blocked resources released.");
      await loadDashboard(token, activeAccount);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Order could not be cancelled");
    } finally {
      setWorking(false);
    }
  }

  function selectAccount(accountId: string, source: Account[] = accounts) {
    const account = source.find((candidate) => candidate.id === accountId);
    if (!account || account.id === activeAccountId) return;
    const marketChanged = account.marketRegion !== marketRegion;
    // The first account response can arrive after the learner has begun searching.
    // Keep that search when initializing the same market; actual switches invalidate it.
    if (activeAccountId || marketChanged) {
      searchGeneration.current++;
      setSearchOpen(false);
      setSearchLoading(false);
      setResults([]);
    }
    setActiveAccountId(account.id);
    setMarketRegion(account.marketRegion);
    window.sessionStorage.setItem("stoxsim-active-account", account.id);
    setPortfolio(null);
    setTradeFeedback(null);
    setOrders([]);
    setTrades([]);
    setError("");
    setNotice("");
    if (!marketChanged) return;
    cancelQuoteRequest();
    setSelected(null);
    selectedRef.current = null;
    setQuote(null);
    setCandles([]);
    setYearCandles([]);
    setStockInsights(null);
    setResults([]);
    setSearch("");
    setIndices([]);
    setMovers(null);
  }

  function switchMarket(region: MarketRegion) {
    const target = marketAccount(accounts, region);
    if (target) selectAccount(target.id);
  }

  async function logout() {
    if (session) {
      await rawRequest<void>(
        "/api/v1/auth/logout",
        { method: "POST" },
      ).catch(() => undefined);
    }
    persistSession(null);
    setAccounts([]);
    setActiveAccountId("");
    window.sessionStorage.removeItem("stoxsim-active-account");
    setPortfolio(null);
    setOrders([]);
    setTrades([]);
    setWatchlist(null);
    setIndices([]);
    setMovers(null);
    setOnboarding(null);
    setTradeFeedback(null);
  }

  async function completeOnboardingIntroduction() {
    try {
      const next = await authorizedRequest<OnboardingState>(
        "/api/v1/onboarding/introduction/complete",
        { method: "POST" },
      );
      setOnboarding(next);
      window.requestAnimationFrame(() => {
        document.getElementById("stock-search")?.scrollIntoView({ behavior: "smooth", block: "center" });
      });
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Onboarding progress could not be saved");
    }
  }

  async function dismissOnboarding() {
    try {
      const next = await authorizedRequest<OnboardingState>(
        "/api/v1/onboarding/dismiss",
        { method: "POST" },
      );
      setOnboarding(next);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Onboarding preference could not be saved");
    }
  }

  async function resumeOnboarding() {
    try {
      const next = await authorizedRequest<OnboardingState>(
        "/api/v1/onboarding/resume",
        { method: "POST" },
      );
      setOnboarding(next);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Onboarding could not be resumed");
    }
  }

  if (!session) {
    return (
      <main className="welcomeShell" id="main-content" tabIndex={-1}>
        <script
          type="application/ld+json"
          dangerouslySetInnerHTML={{
            __html: JSON.stringify(HOME_FAQ_STRUCTURED_DATA).replace(/</g, "\\u003c"),
          }}
        />
        <header className="welcomeNav"><Brand /><PublicNavigation /></header>
        <section className="welcomeGrid">
          <div className="welcomeCopy">
            <span className="eyebrow">FREE PAPER TRADING · AI-ASSISTED MARKET RESEARCH</span>
            <h1>Paper Trade Like Never Before.</h1>
            <p className="welcomeTagline">Research smarter. Practice better.</p>
            <p>Research Indian and US stocks and ETFs, examine ideas with Finwiz AI, and practise with virtual money. Keep a strategy journal, review your decisions, and learn what to investigate next.</p>
            <div className="featureRow">
              <span>India &amp; US markets</span><span>Virtual portfolios</span><span>Finwiz AI</span>
            </div>
            <div className={discoveryStyles.heroGraphic}><PublicFeatureVisual kind="candles" /></div>
          </div>
          <form className="authCard" id="get-started" onSubmit={submitAuth}>
            <div className="authTabs">
              <button type="button" aria-pressed={authMode === "register"} className={authMode === "register" ? "active" : ""} onClick={() => setAuthMode("register")}>Create account</button>
              <button type="button" aria-pressed={authMode === "login"} className={authMode === "login" ? "active" : ""} onClick={() => setAuthMode("login")}>Sign in</button>
            </div>
            <h2>{authMode === "register" ? "Your research and practice space" : "Welcome back"}</h2>
            <p>{authMode === "register" ? "Free, educational and no brokerage account required." : "Return to your research, practice and reviews."}</p>
            {authMode === "register" && (
              <label>Display name<input required minLength={2} value={authForm.displayName} onChange={(event) => setAuthForm({ ...authForm, displayName: event.target.value })} placeholder="Market learner" /></label>
            )}
            {authMode === "register" && referralCode && <p>Invite code applied. <button type="button" className="authHelpLink" onClick={() => { saveReferralCode(); setReferralCode(undefined); }}>Remove invite</button></p>}
            <label>Email<input required autoComplete="email" type="email" value={authForm.email} onChange={(event) => setAuthForm({ ...authForm, email: event.target.value })} placeholder="you@example.com" /></label>
            <label>Password<input required autoComplete={authMode === "register" ? "new-password" : "current-password"} minLength={8} type="password" value={authForm.password} onChange={(event) => setAuthForm({ ...authForm, password: event.target.value })} placeholder="At least 8 characters" /></label>
            {authMode === "register" && (
              <label className="legalConsent">
                <input
                  required
                  type="checkbox"
                  checked={authForm.termsAccepted}
                  onChange={(event) => setAuthForm({ ...authForm, termsAccepted: event.target.checked })}
                />
                <span>
                  I agree to the <a href="/terms" target="_blank" rel="noreferrer">Terms of Use</a> and
                  consent to the processing described in the <a href="/privacy" target="_blank" rel="noreferrer">Privacy Notice</a>.
                </span>
              </label>
            )}
            {authMode === "login" && <a className="authHelpLink" href="/forgot-password">Forgot password?</a>}
            <GoogleSignInLink register={authMode === "register"} />
            {error && <WorkspaceNotice tone="error" className="message errorMessage">{error}</WorkspaceNotice>}
            <WorkspaceButton className="primaryButton wide" disabled={working}>{working ? "Setting up…" : authMode === "register" ? "Start Now!" : "Open dashboard"}</WorkspaceButton>
            <small>StoxSim is an educational simulator. No real orders or investment advice.</small>
          </form>
        </section>
        <section className="welcomeSeo" aria-labelledby="stoxsim-overview">
          <div className="welcomeSeoIntro">
            <span className="eyebrow">FOR CURIOUS MARKET MINDS</span>
            <h2 id="stoxsim-overview">From a market question to a better-informed decision</h2>
            <p>For beginners building confidence, enthusiasts testing ideas, and researchers and investors examining evidence. One workspace connects research, virtual practice and reflection.</p>
          </div>
          <div className="welcomeSeoGrid">
            <article>
              <strong>01</strong>
              <h3>Learn without financial risk</h3>
              <p>Buy 20 virtual shares at ₹100 and sell at ₹105. Your gross gain is ₹100. Use the <a href="/calculators/trading-pnl">P&amp;L calculator</a> to see how round-trip costs change the result.</p>
              <a href="/paper-trading">Explore paper trading <span aria-hidden="true">→</span></a>
            </article>
            <article>
              <strong>02</strong>
              <h3>Practise Indian-market workflows</h3>
              <p>Follow Indian market sessions, work in rupees and review holdings in a dedicated ₹5 lakh practice portfolio.</p>
              <a href="/stock-market-simulator-india">Explore the India simulator <span aria-hidden="true">→</span></a>
            </article>
            <article>
              <strong>03</strong>
              <h3>Build a repeatable learning habit</h3>
              <p>Use watchlists, guided milestones and portfolio reviews to focus on process instead of chasing quick returns.</p>
              <a href="/learn-stock-trading">See the learning path <span aria-hidden="true">→</span></a>
            </article>
          </div>
        </section>
        <PublicDiscovery />
        <section className="welcomeFaq" aria-labelledby="stoxsim-faq">
          <div>
            <span className="eyebrow">COMMON QUESTIONS</span>
            <h2 id="stoxsim-faq">Understand StoxSim before you begin</h2>
          </div>
          <dl>
            {HOME_FAQ.map(({ question, answer }) => (
              <div key={question}>
                <dt>{question}</dt>
                <dd>{answer}</dd>
              </div>
            ))}
          </dl>
        </section>
        <footer className="legalFooter welcomeLegalFooter">
          <span>StoxSim · Educational paper trading</span>
          <nav aria-label="Site information">
            <PublicLinks />
            <a href="/paper-trading">Paper trading</a>
            <a href="/stock-market-simulator-india">India simulator</a>
            <a href="/learn-stock-trading">Learn</a>
            <a href="/terms">Terms</a>
            <a href="/privacy">Privacy</a>
            <a href="/cookies">Cookies</a>
            <a href="/disclaimer">Risk disclaimer</a>
            <a href="/status">Status</a>
          </nav>
          <SocialLinks />
        </footer>
      </main>
    );
  }

  return (
    <main className="appShell" id="main-content" tabIndex={-1}>
      <OnboardingJourney
        state={onboarding}
        onCompleteIntroduction={completeOnboardingIntroduction}
        onDismiss={dismissOnboarding}
      />
      <header className="appHeader">
        <Brand />
        <div className="marketSwitch" aria-label="Market selection">
          <button
            type="button"
            className={marketRegion === "INDIA" ? "active" : ""}
            aria-pressed={marketRegion === "INDIA"}
            onClick={() => switchMarket("INDIA")}
          ><span>🇮🇳</span> India</button>
          <button
            type="button"
            className={marketRegion === "UNITED_STATES" ? "active" : ""}
            aria-pressed={marketRegion === "UNITED_STATES"}
            onClick={() => switchMarket("UNITED_STATES")}
          ><span>🇺🇸</span> US</button>
        </div>
        <a className="headerSearch" href="/#stock-search" aria-label="Jump to stock and ETF search">⌕ Search stocks, ETFs</a>
        <a className="labLink" href="/scenario-lab" target="_blank" rel="noopener">Scenario Lab ↗</a>
      </header>

      <section className={`marketBanner ${market?.phase === "REGULAR" ? "open" : "closed"}`}>
        <div><span className="pulse" /><div><strong>{marketDataStatus}</strong><small>{primaryExchange} · {market?.timezone ?? (marketRegion === "INDIA" ? "Asia/Kolkata" : "America/New_York")}</small></div></div>
        <div className="bannerStatusGroup"><div className={`streamBadge ${marketDataStatus.toLowerCase()}`}><i />{marketDataStatus}</div><div className="bannerRight"><span>Next transition</span><strong>{dateTime(market?.nextTransition)}</strong></div></div>
      </section>

      <section className="indexStrip" aria-label={marketRegion === "INDIA" ? "Indian market indices" : "United States market benchmarks"}>
        {displayedIndices.map((index) => {
          const rising = (index.change ?? 0) >= 0;
          return <article className="indexCard" key={index.code}>
            <div><span>{index.label}</span><small>{index.exchange || "MARKET"}</small></div>
            <strong>{index.value == null ? "—" : number(index.value)}</strong>
            <div className="indexMove"><span className={index.value == null ? "muted" : rising ? "positive" : "negative"}>{index.value == null ? "Preparing snapshot" : `${rising ? "+" : ""}${number(index.change)} · ${rising ? "+" : ""}${number(index.changePercent)}%`}</span><i className={marketDataStatus.toLowerCase()} title={marketDataStatus} /></div>
            <small className="indexTimestamp">{marketDataStatus}</small>
          </article>;
        })}
      </section>

      {!session.user.emailVerified && <div className="message verificationMessage" role="status">
        Verify your email to secure account recovery. <a href="/settings">Open settings</a>
      </div>}
      {(error || notice) && <div className={`message ${error ? "errorMessage" : "successMessage"}`} role={error ? "alert" : "status"} aria-live="polite">{error || notice}<button type="button" aria-label="Dismiss message" onClick={() => { setError(""); setNotice(""); }}>×</button></div>}
      {market?.phase === "CALENDAR_UNAVAILABLE" && <p role="status">The exchange schedule is not yet verified. Order entry is temporarily unavailable; you can still cancel existing orders.</p>}
      {activeAccount && !activeAccount.active && <div className="message accountLockedMessage">
        This paid sandbox is locked. Its history remains visible, but new and modified orders are disabled until the entitlement is active.
      </div>}

      <section className="dashboardHeading">
        <div><span className="eyebrow">{rewardAccount ? "REFERRAL PRACTICE" : activeAccount?.accountKind === "SANDBOX" ? "EXTRA PRACTICE" : "YOUR PRACTICE"} · {marketName.toUpperCase()} PORTFOLIO</span><h1>Good day, {session.user.displayName.split(" ")[0]}.</h1></div>
        <div className={`dataBadge ${marketDataStatus.toLowerCase()}`}><span />{marketDataStatus}</div>
      </section>

      {portfolio && <PortfolioPricingNotice holdings={portfolio.holdings} />}
      <section className="metricGrid" aria-label="Portfolio overview" aria-busy={loading}>
        <Metric label="Account value" value={displayMoney(portfolio?.totalAccountValue)} sub={`${rewardAccount ? "Net contributions" : "Started with"} ${displayMoney(portfolio?.startingCapital)}`} />
        <Metric label="Available cash" value={displayMoney(portfolio?.availableCash)} sub={`${displayMoney(portfolio?.blockedCash)} blocked`} />
        <Metric label="Unrealized P/L" value={displayMoney(portfolio?.unrealizedProfitLoss)} tone={(portfolio?.unrealizedProfitLoss ?? 0) >= 0 ? "positive" : "negative"} sub="Across current holdings" />
        <Metric label={rewardAccount ? "P/L as % of contributions" : "Total return"} value={rewardAccount && !portfolio?.startingCapital ? "—" : `${number(portfolio?.totalReturnPercent)}%`} tone={(portfolio?.totalReturnPercent ?? 0) >= 0 ? "positive" : "negative"} sub={`${displayMoney(portfolio?.totalProfitLoss)} all time`} />
      </section>


      <nav className="dashboardShortcuts" aria-label="Dashboard shortcuts">
        <a href="/portfolio">Portfolio details <span aria-hidden="true">↗</span></a>
        <a href="#dashboard-watchlist">Watchlist <span aria-hidden="true">↓</span></a>
        <a href="/#stock-search">Research instruments <span aria-hidden="true">↓</span></a>
        <a href="/progress">Learning progress <span aria-hidden="true">↗</span></a>
      </nav>
      <ResearchHome userId={session.user.id} />
      <HomeRecommendation userId={session.user.id} />
      <Notifications compact />
      <FeatureJourney userId={session.user.id} onboarding={onboarding}
        request={() => authorizedRequest<JourneyState>("/api/v1/onboarding/journey")}
        dismiss={dismissOnboarding} resume={resumeOnboarding} introduce={completeOnboardingIntroduction} />

      {tradeFeedback && <FinwizTradeFeedback feedback={tradeFeedback} onDismiss={() => setTradeFeedback(null)} />}

      <section className="panel moversPanel">
        <div className="moversHeader">
          <div><span className="kicker">MARKET OVERVIEW</span><h2>Top movers</h2><p>{marketRegion === "INDIA" ? "Leading NIFTY 100 gainers and losers by change from the previous close." : "Explore the available US gainers and losers. The label below shows whether coverage is market-wide or limited to large companies."}</p></div>
          <div className="moversMeta"><span className={`quoteStatus ${marketDataStatus.toLowerCase()}`}>{marketDataStatus}</span><small>{movers?.generatedAt ? `Updated ${dateTime(movers.generatedAt)}` : "Building the first market snapshot"}</small></div>
        </div>
        <div className="moverTabs" role="tablist" aria-label="Market mover category">
          <button type="button" role="tab" aria-selected={moverTab === "gainers"} className={moverTab === "gainers" ? "active" : ""} onClick={() => setMoverTab("gainers")}>Gainers</button>
          <button type="button" role="tab" aria-selected={moverTab === "losers"} className={moverTab === "losers" ? "active" : ""} onClick={() => setMoverTab("losers")}>Losers</button>
          <span>{movers?.universe === "US_MARKET" ? "US MARKET" : movers?.universe === "US_LARGE_CAP" ? "US LARGE CAP" : "NIFTY 100"}</span>
        </div>
        <div className="moversTableWrap">
          <table className="moversTable">
            <thead><tr><th>Company</th><th>Market price</th><th>Day change</th><th>Volume</th></tr></thead>
            <tbody>
              {visibleMovers.map((mover) => {
                const rising = mover.changePercent >= 0;
                return <tr key={mover.instrumentKey}>
                  <td><span className="moverMonogram">{mover.symbol.slice(0, 2)}</span><a className="stockListingLink" href={stockHref(mover.exchange, mover.symbol)}><strong>{mover.name}</strong><small>{mover.symbol} · {mover.exchange}</small></a></td>
                  <td><strong>{displayMoney(mover.lastPrice)}</strong><small>{marketDataStatus}</small></td>
                  <td className={rising ? "positive" : "negative"}><strong>{rising ? "+" : ""}{displayMoney(mover.change)}</strong><small>{rising ? "+" : ""}{number(mover.changePercent)}%</small></td>
                  <td><strong>{mover.volume == null ? "—" : number(mover.volume)}</strong></td>
                </tr>;
              })}
              {!visibleMovers.length && <tr><td colSpan={4} className="emptyCell">{marketRegion === "INDIA" ? "StoxSim is preparing the first verified NIFTY 100 market snapshot." : "StoxSim is preparing the first verified USA mover snapshot."} It will remain available after the market closes.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>

      {marketRegion === "INDIA" && <section className="panel derivativesDiscovery" aria-labelledby="derivatives-heading">
        <div><span className="kicker">VIRTUAL DERIVATIVES</span><h2 id="derivatives-heading">Futures &amp; Options</h2>
          <p>Explore index futures and long calls and puts in a dedicated workspace.</p><small>{derivativesStatus}</small></div>
        <a className="primaryLink" href="/markets/derivatives" target="_blank" rel="noopener noreferrer">{derivativesAvailable ? "Open F&O workspace" : "View F&O availability"} <span>(new tab)</span> ↗</a>
      </section>}
      <section className="workspaceGrid">
        <div className="leftRail">
          <article className="panel searchPanel" id="stock-search">
            <div className="panelHeading"><div><span className="kicker">DISCOVER</span><h2>{marketRegion === "INDIA" ? bseAvailable ? "Find an Indian stock or ETF" : "Find an NSE stock or ETF" : "Find a US stock or ETF"}</h2></div><span className="shortcut" title="Open workspace search with Ctrl or Command + K">Ctrl / ⌘ K</span></div>
            {standardAccount && onboarding?.nextStep === "FIRST_TRADE" && !selected && <FirstTradeCoach step={1} onDismiss={dismissOnboarding} />}
            <form className="searchBox" role="search" onSubmit={searchInstruments}><span aria-hidden="true">⌕</span><input aria-label="Search stocks" value={search} onChange={(event) => updateSearch(event.target.value)} maxLength={100} aria-controls="stock-search-results" aria-describedby="stock-search-status" placeholder={marketRegion === "INDIA" ? "Search Reliance, TCS, NIFTYBEES…" : "Search Apple, Nvidia, SPY…"} /><button disabled={working || search.trim().length < 2}>Search</button></form>
            {marketRegion === "INDIA" && <label className="cashExchangeFilter">Exchange
              <select value={exchangeFilter} onChange={event => {
                searchGeneration.current++;
                setExchangeFilter(event.target.value as typeof exchangeFilter);
                setSearchOpen(true);
              }}><option value="ALL">All exchanges</option><option value="NSE">NSE</option><option value="BSE" disabled={!bseAvailable}>BSE{bseAvailable ? "" : " · unavailable"}</option></select>
            </label>}
            {marketRegion === "INDIA" && <p className="marketAvailability">{bseStatus}</p>}
            <p id="stock-search-status" role="status">{searchError || (searchOpen && search.trim().length >= 2
              ? searchLoading ? "Finding matches…" : results.length ? `${results.length} matching stocks and ETFs` : "No matching stocks or ETFs found."
              : marketRegion === "INDIA" ? bseAvailable ? "Type 2 or more characters for NSE and BSE listings." : "Type 2 or more characters. NSE stocks and ETFs only." : "Type 2 or more characters to find US stocks and ETFs.")}</p>
            {results.length > 0 && <div id="stock-search-results" className="searchResults" aria-label="Matching stocks and ETFs">{results.map((instrument) => <div className="stockSearchResult" key={instrument.id}><a className="stockListingLink" href={stockHref(instrument.exchange, instrument.tradingSymbol)}><strong>{instrument.tradingSymbol}</strong><span>{instrument.name}</span><small>{instrument.exchange} · {instrument.instrumentType}</small></a><button type="button" aria-label={`Quick quote for ${instrument.tradingSymbol} on ${instrument.exchange}`} onClick={() => chooseInstrument(instrument)}>Quick quote</button></div>)}</div>}
            {!selected && <div className="searchEmpty"><span>⌁</span><p>Search for a company to view its quote and open a paper order ticket.</p></div>}
            {selected && quote && (
              <div className="quoteCard" data-exchange={selected.exchange} data-market-region={selected.marketRegion}>
                <div className="quoteTop"><div><span className="symbolIcon">{selected.tradingSymbol.slice(0, 2)}</span><div><h3>{selected.tradingSymbol}</h3><p>{selected.name}</p></div></div><div className="quoteActions"><button type="button" className={watchedItem ? "watchButton watching" : "watchButton"} disabled={working || Boolean(watchedItem)} onClick={addSelectedToWatchlist}>{watchedItem ? "★ Watching" : "☆ Watch"}</button><span className={`quoteStatus ${(quote.dataStatus ?? marketDataStatus).toLowerCase()}`}>{quote.dataStatus ?? marketDataStatus}</span></div></div>
                <div className="quotePrice"><div><strong>{displayMoney(quote.lastPrice)}</strong><QuoteMove quote={quote} currency={activeCurrency} /></div><span>{dateTime(quote.exchangeTimestamp)}</span></div>
                <PricingNotice source={quote.pricingSource} />
                <div className="quoteStats"><div><span>Open</span><strong>{displayMoneyOrDash(quote.open)}</strong></div><div><span>High</span><strong>{displayMoneyOrDash(quote.high)}</strong></div><div><span>Low</span><strong>{displayMoneyOrDash(quote.low)}</strong></div><div><span>Prev. close</span><strong>{displayMoneyOrDash(quote.previousClose)}</strong></div></div>
                <div className="chartBlock">
                  <div className="chartHeader"><div><span>Price chart</span><small>{marketRegion === "INDIA" ? `${intervalLabel(chartRange)} OHLC from Upstox` : `${intervalLabel(chartRange)} OHLC from Alpaca`}</small></div><div className="rangeTabs">{chartRanges.map((range) => <button type="button" key={range} className={chartRange === range ? "active" : ""} onClick={() => setChartRange(range)}>{rangeLabel(range)}</button>)}</div></div>
                  <PriceHistoryChart interval={intervalLabel(chartRange)} key={selected.id} candles={candles} loading={chartLoading} error={chartError} currency={activeCurrency} exchange={selected.exchange} provider={marketRegion === "INDIA" ? "Upstox" : "Alpaca"} />
                </div>
                <StockPerformance quote={quote} candles={yearCandles} currency={activeCurrency} />
                <StockFundamentals
                  insights={stockInsights}
                  loading={insightsLoading}
                  period={financialPeriod}
                  onPeriodChange={setFinancialPeriod}
                />
              </div>
            )}
          </article>

          <article className="panel">
            <div className="panelHeading"><div><span className="kicker">PORTFOLIO</span><h2>Your holdings</h2></div><span className="panelMeta">{portfolio?.holdings.length ?? 0} positions</span></div>
            <div className="tableWrap"><table><thead><tr><th>Stock</th><th>Quantity</th><th>Average cost</th><th>Current price</th><th>Value</th><th>Profit/Loss</th></tr></thead><tbody>
              {(portfolio?.holdings ?? []).map((position) => <tr key={position.holdingId}><td><a className="stockListingLink" href={stockHref(position.exchange, position.symbol)}><strong>{position.symbol}</strong><small>{position.name} · {position.exchange}</small></a></td><td>{position.quantity}<small>{position.blockedQuantity ? `${position.blockedQuantity} blocked` : "available"}</small></td><td>{displayMoney(position.averagePrice)}</td><td>{displayMoney(position.currentPrice)}<small className={position.pricingStatus.toLowerCase()}>{position.pricingStatus} · {priceSourceLabel(position.pricingSource)}</small></td><td>{displayMoney(position.marketValue)}</td><td className={position.unrealizedProfitLoss >= 0 ? "positive" : "negative"}>{displayMoney(position.unrealizedProfitLoss)}<small>{number(position.returnPercent)}%</small></td></tr>)}
              {!portfolio?.holdings.length && <tr><td colSpan={6} className="emptyCell">Your first executed buy will appear here.</td></tr>}
            </tbody></table></div>
          </article>

          <article className="panel">
            <div className="panelHeading"><div><span className="kicker">ACTIVITY</span><h2 id="recent-trades">Recent trades</h2></div><span className="panelMeta">Charges included</span></div>
            <div className="activityList">{trades.slice(0, 6).map((trade) => <div className="activityRow" key={trade.id}><span className={`sidePill ${trade.side.toLowerCase()}`}>{trade.side}</span><div><strong>{trade.symbol} · {trade.quantity} shares</strong><small>{dateTime(trade.executedAt)} · Practice trade</small></div><div><strong>{displayMoney(trade.netCashEffect)}</strong><small>{displayMoney(trade.charges)} simulated charges</small></div></div>)}{!trades.length && <div className="emptyState">No executed trades yet.</div>}</div>
          </article>
        </div>

        <aside className="rightRail">
          <article className="panel watchlistPanel" id="dashboard-watchlist">
            <div className="panelHeading"><div><span className="kicker">LIVE LIST</span><h2>{watchlist?.name ?? "My Watchlist"}</h2></div><span className="countPill">{visibleWatchlistItems.length}</span></div>
            <div className="watchlistRows">
              {visibleWatchlistItems.map((item) => {
                const rising = (item.change ?? 0) >= 0;
                return <div className="watchlistRow" key={item.itemId}>
                  <a className="watchlistSelect stockListingLink" href={stockHref(item.exchange, item.symbol)}><span><strong>{item.symbol}</strong><small>{item.exchange} · {priceSourceLabel(item.pricingSource)}</small></span><span><strong>{item.lastPrice == null ? "—" : displayMoney(item.lastPrice)}</strong><small className={rising ? "positive" : "negative"}>{item.changePercent == null ? "Awaiting tick" : `${rising ? "+" : ""}${number(item.changePercent)}%`}</small></span></a>
                  <button type="button" className="watchlistRemove" aria-label={`Remove ${item.symbol} from watchlist`} title="Remove" disabled={working} onClick={() => removeWatchlistItem(item)}>×</button>
                </div>;
              })}
              {!visibleWatchlistItems.length && <div className="emptyState compact">Open a stock and choose Watch to receive continuous price updates.</div>}
            </div>
          </article>

          <form className="panel orderTicket" id="paper-order-ticket" tabIndex={-1} onSubmit={placeOrder}>
            <div className="panelHeading"><div><span className="kicker">PAPER ORDER</span><h2>Place a practice order</h2></div><WorkspaceBadge className="deliveryPill">SIMULATED</WorkspaceBadge></div>
            {standardAccount && onboarding?.nextStep === "FIRST_TRADE" && selected && <FirstTradeCoach step={2} onDismiss={dismissOnboarding} />}
            <div className="sideToggle"><button type="button" className={side === "BUY" ? "buy active" : ""} aria-pressed={side === "BUY"} onClick={() => setSide("BUY")}>Buy</button><button type="button" className={side === "SELL" ? "sell active" : ""} aria-pressed={side === "SELL"} onClick={() => setSide("SELL")}>Sell</button></div>
            <label>Stock<input value={selected?.tradingSymbol ?? ""} readOnly placeholder="Choose a stock from search" /></label>
            {selected && <p className="fieldHelp">{selected.exchange} · {selected.name}{!quote && !working ? " · Quote unavailable" : ""}</p>}
            <div className="fieldGrid"><label>Order type<select aria-describedby="order-type-help" value={orderType} onChange={(event) => setOrderType(event.target.value as OrderType)}><option value="MARKET">Market order</option><option value="LIMIT">Limit order</option></select></label><label>Quantity<input type="number" min="1" step="1" value={quantity} onChange={(event) => setQuantity(event.target.value)} /></label></div>
            <p className="fieldHelp" id="order-type-help">{orderType === "MARKET" ? "A market order uses the next available simulated price." : "A limit order executes only at your chosen price or better."}</p>
            {orderType === "LIMIT" && <label>Limit price<input type="number" min="0.01" step={selected?.tickSize ?? 0.05} value={limitPrice} onChange={(event) => setLimitPrice(event.target.value)} /></label>}
            {bseOrderBlocked ? <p role="status">{bseAvailable ? "A current BSE provider quote is required for this order." : "BSE practice orders are unavailable."}</p>
              : quote && <PricingNotice source={quote.pricingSource} />}
            <div className="estimateBox"><div><span>Estimated turnover</span><strong>{displayMoney(chargeEstimate?.turnover)}</strong></div><div><span>Simulated charges</span><strong>{displayMoney(chargeEstimate?.totalCharges)}</strong></div><div className="estimateTotal"><span>{side === "BUY" ? "Estimated debit" : "Estimated credit"}</span><strong>{displayMoney(chargeEstimate ? chargeEstimate.turnover + (side === "BUY" ? chargeEstimate.totalCharges : -chargeEstimate.totalCharges) : 0)}</strong></div>{chargeEstimate && <small>{chargeEstimate.scheduleVersion} · final amount uses execution price</small>}</div>
            <button className={`orderButton ${side.toLowerCase()}`} disabled={!selected || !quote || working || bseOrderBlocked || !activeAccount?.active || selected.marketRegion !== activeAccount.marketRegion}>{working ? "Working…" : activeAccount && !activeAccount.active ? "Sandbox locked" : `${side === "BUY" ? "Place buy" : "Place sell"} order`}</button>

          </form>

          <article className="panel">
            <div className="panelHeading"><div><span className="kicker">PENDING</span><h2 id="open-orders" tabIndex={-1}>Open orders</h2></div><span className="countPill">{openOrders.length}</span></div>
            <div className="orderList">{openOrders.map((order) => <div className="openOrder" key={order.id}><div><span className={`sidePill ${order.side.toLowerCase()}`}>{order.side}</span><strong>{order.symbol}</strong><small>{order.quantity} · {order.orderType}{order.limitPrice ? ` @ ${displayMoney(order.limitPrice)}` : ""}</small></div><button type="button" onClick={() => cancelOrder(order.id)}>Cancel</button></div>)}{!openOrders.length && <div className="emptyState compact">No cash or shares are currently blocked by open orders.</div>}</div>
          </article>

          <article className="learnCard"><span>STOXSIM NOTE</span><h3>Charges change the lesson.</h3><p>Buy charges are included in your cost basis. Sell charges reduce realized returns. Every schedule is versioned and marked simulated.</p>{onboarding?.dismissed && <button type="button" onClick={() => void resumeOnboarding()}>Resume onboarding</button>}</article>
        </aside>
      </section>
      <footer className="legalFooter">
        <span>StoxSim · Educational paper trading</span>
        <nav aria-label="Legal">
          <a href="/terms">Terms</a>
          <a href="/privacy">Privacy</a>
          <a href="/cookies">Cookies</a>
          <a href="/disclaimer">Risk disclaimer</a>
            <a href="/status">Status</a>
        </nav>
        <a href="/disclaimer">About StoxSim</a>
        <SocialLinks />
      </footer>
    </main>
  );
}


function Metric({ label, value, sub, tone = "" }: { label: string; value: string; sub: string; tone?: string }) {
  return <article className="metric"><span>{label}</span><strong className={tone}>{value}</strong><small>{sub}</small></article>;
}

function QuoteMove({ quote, currency }: { quote: Quote; currency: CurrencyCode }) {
  if (quote.previousClose == null || quote.previousClose <= 0) return null;
  const change = quote.lastPrice - quote.previousClose;
  const percent = (change / quote.previousClose) * 100;
  const rising = change >= 0;
  return <small className={`quoteMove ${rising ? "positive" : "negative"}`}>
    {rising ? "+" : ""}{money(change, currency)} ({rising ? "+" : ""}{number(percent)}%)
  </small>;
}

function StockPerformance({ quote, candles, currency }: { quote: Quote; candles: Candle[]; currency: CurrencyCode }) {
  const valid = candles.filter((candle) =>
    Number.isFinite(candle.low) && Number.isFinite(candle.high)
  );
  const yearLow = valid.length ? Math.min(...valid.map((candle) => candle.low)) : undefined;
  const yearHigh = valid.length ? Math.max(...valid.map((candle) => candle.high)) : undefined;

  return <section className="stockSection performanceSection">
    <div className="stockSectionHeading"><div><h4>Performance</h4><p>Today and trailing 52-week trading range</p></div></div>
    <div className="rangeMeters">
      <RangeMeter label="Today" low={quote.low} high={quote.high} current={quote.lastPrice} currency={currency} />
      <RangeMeter label="52 week" low={yearLow} high={yearHigh} current={quote.lastPrice} currency={currency} />
    </div>
    <div className="performanceStats">
      <div><span>Open price</span><strong>{moneyOrDash(quote.open, currency)}</strong></div>
      <div><span>Previous close</span><strong>{moneyOrDash(quote.previousClose, currency)}</strong></div>
      <div><span>Volume</span><strong>{compactNumber(quote.volume)}</strong></div>
      <div><span>Market</span><strong>{quote.dataStatus}</strong></div>
    </div>
  </section>;
}

function RangeMeter({
  label,
  low,
  high,
  current,
  currency,
}: {
  label: string;
  low?: number;
  high?: number;
  current?: number;
  currency: CurrencyCode;
}) {
  const ready = low != null && high != null && current != null && high > low;
  const position = ready
    ? Math.min(100, Math.max(0, ((current - low) / (high - low)) * 100))
    : 50;
  return <div className="rangeMeter">
    <div className="rangeLabels"><span>{label} low<strong>{moneyOrDash(low, currency)}</strong></span><span>{label} high<strong>{moneyOrDash(high, currency)}</strong></span></div>
    <div className={`rangeTrack ${ready ? "" : "unavailable"}`}><i style={{ left: `${position}%` }} /></div>
  </div>;
}

function StockFundamentals({
  insights,
  loading,
  period,
  onPeriodChange,
}: {
  insights: StockInsights | null;
  loading: boolean;
  period: FinancialPeriod;
  onPeriodChange: (period: FinancialPeriod) => void;
}) {
  const providerLabel = insights?.provider === "SEC_EDGAR"
    ? "SEC EDGAR filings"
    : insights?.provider?.startsWith("UPSTOX")
      ? "Upstox"
      : insights?.provider?.replaceAll("_", " ") ?? "the configured provider";
  const profile = insights?.profile;
  const showSector = Boolean(profile?.sector);
  const showSectorMarketCap = profile?.sectorMarketCapInrFormatted != null
    || profile?.sectorMarketCapInrCrore != null;

  return <section className="stockSection fundamentalsSection">
    <div className="stockSectionHeading">
      <div><h4>Fundamentals</h4><p>Company filing data supplied by {providerLabel}</p></div>
      {insights && <span className={`insightsStatus ${insights.status.toLowerCase()}`}>{insights.status}</span>}
    </div>
    {loading && !insights && <div className="insightsLoading"><span className="chartLoader" />Loading company fundamentals…</div>}
    {!loading && !insights && <div className="insightsEmpty">Company fundamentals are temporarily unavailable.</div>}
    {insights && <>
      {insights.message && <p className="insightsNotice">{insights.message}</p>}
      {profile && <div className="companyProfile">
        {showSector && <div><span>Sector</span><strong>{profile.sector}</strong></div>}
        {showSectorMarketCap && <div><span>Sector market cap</span><strong>{profile.sectorMarketCapInrFormatted ?? crore(profile.sectorMarketCapInrCrore)}</strong></div>}
        {profile.description && <p>{profile.description}</p>}
      </div>}
      <div className="ratioGrid">
        {insights.ratios.map((ratio) => <div key={ratio.name} className="ratioItem">
          <span>{ratio.name}</span><strong>{ratio.companyValue ?? "—"}</strong>
          {ratio.sectorValue && <small>Sector {ratio.sectorValue}</small>}
        </div>)}
        {!insights.ratios.length && <div className="insightsEmpty compact">Valuation ratios are unavailable for this stock.</div>}
      </div>
      <div className="financialSection">
        <div className="financialHeader">
          <div>
            <h4>Financial performance</h4>
            <p>{insights.financials?.statementType ?? "Reported financial statements"} · {insights.financials?.unitsIn ?? "reported units"}</p>
          </div>
          <div className="financialTabs">
            <button type="button" className={period === "quarterly" ? "active" : ""} onClick={() => onPeriodChange("quarterly")}>Quarterly</button>
            <button type="button" className={period === "yearly" ? "active" : ""} onClick={() => onPeriodChange("yearly")}>Yearly</button>
          </div>
        </div>
        <FinancialChart financials={insights.financials} loading={loading} />
      </div>
      <small className="insightsAsOf">Source: {providerLabel} · refreshed {dateTime(insights.asOf)}</small>
    </>}
  </section>;
}

function FinancialChart({
  financials,
  loading,
}: {
  financials?: FinancialPerformance;
  loading: boolean;
}) {
  const metricKey = (category: string) => category
    .trim()
    .toLowerCase()
    .replaceAll(/[^a-z0-9]+/g, "_")
    .replaceAll(/^_+|_+$/g, "");
  const revenue = financials?.metrics.find((metric) => metricKey(metric.category) === "revenue");
  const profit = financials?.metrics.find((metric) =>
    ["net_profit", "net_income"].includes(metricKey(metric.category))
  );
  const revenuePoints = [...(revenue?.history ?? [])].reverse().slice(-5);
  const profitByPeriod = new Map((profit?.history ?? []).map((point) => [point.period, point]));
  const maximum = Math.max(
    1,
    ...revenuePoints.flatMap((point) => [
      Math.abs(point.value),
      Math.abs(profitByPeriod.get(point.period)?.value ?? 0),
    ]),
  );

  const formatted = (value?: number) => financialValue(value, financials?.unitsIn);

  if (loading && !financials) return <div className="financialEmpty"><span className="chartLoader" />Updating financial history…</div>;
  if (!revenuePoints.length) return <div className="financialEmpty">Financial history is unavailable for this stock.</div>;

  const latestRevenue = revenuePoints.at(-1);
  const latestProfit = latestRevenue ? profitByPeriod.get(latestRevenue.period) : undefined;
  return <div className="financialChart">
    <div className="financialLegend">
      <div><i className="revenue" /><span>Revenue</span><strong>{formatted(latestRevenue?.value)} <small className={latestRevenue?.change?.startsWith("-") ? "negative" : "positive"}>{latestRevenue?.change}</small></strong></div>
      <div><i className="profit" /><span>Net profit</span><strong>{formatted(latestProfit?.value)} <small className={latestProfit?.change?.startsWith("-") ? "negative" : "positive"}>{latestProfit?.change}</small></strong></div>
    </div>
    <div className="financialPlot">
      {revenuePoints.map((point) => {
        const profitPoint = profitByPeriod.get(point.period);
        return <div className="financialGroup" key={point.period}>
          <div className="financialBars">
            <i className="revenue" title={`Revenue ${formatted(point.value)}`} style={{ height: `${Math.max(5, (Math.abs(point.value) / maximum) * 100)}%` }} />
            <i className="profit" title={`Net profit ${formatted(profitPoint?.value)}`} style={{ height: `${Math.max(3, (Math.abs(profitPoint?.value ?? 0) / maximum) * 100)}%` }} />
          </div>
          <span>{point.period}</span>
        </div>;
      })}
    </div>
  </div>;
}
