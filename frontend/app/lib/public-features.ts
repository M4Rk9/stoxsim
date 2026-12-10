export type PublicFeature = { slug:string; name:string; title:string; description:string; example:string; limitation:string; workspace:string; visual:"bars"|"scenario"|"news"|"candles"|"payoff"; steps:string[] };
export const publicFeatures: PublicFeature[] = [
  {
    "slug": "finwiz-ai",
    "name": "Finwiz AI",
    "title": "AI-assisted stock research",
    "description": "Ask financial questions, clarify financial ratios and challenge a research thesis using Finwiz AI. Check the underlying evidence before acting.",
    "example": "Compare two hypothetical businesses: one earns ₹10 on ₹100 of equity and another earns ₹15 on ₹100. The second has higher return on equity, but debt and accounting differences can change the interpretation.",
    "limitation": "AI research is fallible. Responses may be incomplete and usage limits apply; verify figures against primary disclosures.",
    "workspace": "/finwiz",
    "visual": "bars",
    "steps": [
      "Ask for an explanation of a ratio rather than a buy or sell instruction.",
      "Compare a company's results over several periods and check the underlying financial statements.",
      "Write down the evidence that would invalidate your thesis."
    ]
  },
  {
    "slug": "scenario-lab",
    "name": "Scenario Lab",
    "title": "Portfolio scenario simulator",
    "description": "Explore how hypothetical market changes could affect a virtual portfolio. Compare assumptions instead of treating a scenario as a prediction.",
    "example": "A portfolio with ₹60,000 in equities and ₹40,000 in cash loses ₹6,000 if equities fall 10% and cash is unchanged. Its hypothetical value becomes ₹94,000.",
    "limitation": "Scenarios are simplified illustrations, not forecasts. Actual prices, correlations and costs may differ.",
    "workspace": "/scenario-lab",
    "visual": "scenario",
    "steps": [
      "Select the portfolio or assumptions available in the workspace.",
      "Consider an adverse outcome alongside a favourable one.",
      "Compare the potential loss against your risk budget."
    ]
  },
  {
    "slug": "stoxie",
    "name": "Stoxie",
    "title": "Stock market news and research context",
    "description": "Follow the evidence behind company headlines. Stoxie brings source-linked company news into a dedicated workspace with watchlist selection and headline filters. Coverage depends on the provider.",
    "example": "If a company announces revenue growth of 12%, check whether profit, cash flow and prior expectations support the headline. A positive headline alone does not establish a sound trade.",
    "limitation": "News coverage is limited and availability varies. Read original sources; no live news feed or AI summary is promised on this page.",
    "workspace": "/stoxie",
    "visual": "news",
    "steps": [
      "Find a company in the research workspace.",
      "Open its available news and check publication date and original source.",
      "Compare the story with reported results and note what remains uncertain."
    ]
  },
  {
    "slug": "strategy-journal",
    "name": "Strategy Journal",
    "title": "Trading journal for deliberate practice",
    "description": "Record a thesis, planned risk and review date. Revisit decisions to separate a sound process from a fortunate result.",
    "example": "An entry at ₹250, stop at ₹240 and target at ₹270 defines ₹10 planned risk and ₹20 potential reward per share. An exit at ₹255 equals 0.5R before charges.",
    "limitation": "Journal entries are private. Stops and targets are plans, not guarantees of fills.",
    "workspace": "/journal",
    "visual": "bars",
    "steps": [
      "Record the reason and evidence before a simulated trade.",
      "Define what would invalidate your idea and when to review it.",
      "Compare the outcome with the original plan, including costs."
    ]
  },
  {
    "slug": "us-markets",
    "name": "US Markets",
    "title": "US stock market paper trading",
    "description": "Explore supported US stocks and ETFs using a separate USD virtual portfolio. Learn how market sessions, currencies and order behaviour differ from India.",
    "example": "Ten virtual shares bought at $50 and sold at $53 produce $30 gross profit. A 3% currency move could alter an INR-based comparison, even though the USD result is unchanged.",
    "limitation": "Market data and instruments depend on provider availability; virtual USD is not convertible to real currency.",
    "workspace": "/#get-started",
    "visual": "candles",
    "steps": [
      "Choose the US market in your practice dashboard.",
      "Research the available company, exchange and quote timestamp.",
      "Review the result in USD and account for simulated costs."
    ]
  },
  {
    "slug": "futures-options",
    "name": "Futures & Options",
    "title": "Futures and options paper trading",
    "description": "Explore supported index futures and long call or put contracts in a dedicated virtual derivatives workspace. Understand expiry and leverage before practising.",
    "example": "A hypothetical long call with strike ₹100 and premium ₹5 has a break-even of ₹105 at expiry before costs. At ₹110 its profit is ₹5 per unit; at ₹95 the premium is lost.",
    "limitation": "Contracts and market data depend on availability. Derivatives involve substantial real-world risk; the example excludes lot size and charges.",
    "workspace": "/markets/derivatives",
    "visual": "payoff",
    "steps": [
      "Check the underlying, expiry, lot size and premium.",
      "Calculate the loss and break-even before submitting a virtual order.",
      "Review contract behaviour as the underlying price and expiry change."
    ]
  },
  {
    "slug": "competitions",
    "name": "Competitions",
    "title": "Paper trading competitions",
    "description": "Use available opt-in virtual competitions to compare practice results and learn from a shared experience without depositing trading capital.",
    "example": "A 5% return on a ₹100,000 starting portfolio and a 5% return on ₹200,000 both represent the same percentage gain despite different rupee profits.",
    "limitation": "Competition rules, eligibility and availability vary. Rankings do not measure skill in isolation.",
    "workspace": "/competitions",
    "visual": "bars",
    "steps": [
      "Read the rules and eligibility of an available competition.",
      "Use a consistent virtual risk budget rather than chasing rank.",
      "Review percentage returns alongside the risks taken."
    ]
  },
  {
    "slug": "stock-research",
    "name": "Stock Research",
    "title": "Stock and ETF research tools",
    "description": "Search supported Indian and US instruments, inspect available price history and company information, and build a research thesis.",
    "example": "A share priced at ₹200 with annual earnings per share of ₹10 has a P/E of 20. Compare it with growth, debt and business quality instead of treating it as a standalone signal.",
    "limitation": "Fundamental and market data may be incomplete, stale or unavailable. Research is educational and not a recommendation.",
    "workspace": "/#stock-search",
    "visual": "candles",
    "steps": [
      "Find a supported listing and confirm the exchange and currency.",
      "Inspect available historical prices and company information.",
      "Use the journal to record your thesis and its limitations."
    ]
  }
];
export const featureHref = (slug:string) => "/features/" + slug;
export const publicDestinations = [
 {name:"Market discovery",href:"/market-discovery",description:"Explore market benchmarks and source-labelled snapshots when signed in.",visual:"candles"},
 {name:"Paper trading",href:"/paper-trading",description:"Practise simulated orders with virtual money.",visual:"candles"},
 {name:"Indian markets",href:"/stock-market-simulator-india",description:"Explore NSE and supported BSE instruments in INR.",visual:"candles"},
 ...publicFeatures.map(f=>({name:f.name,href:featureHref(f.slug),description:f.description,visual:f.visual})),
 {name:"Learning Path",href:"/learn-stock-trading",description:"Build a repeatable research and practice routine.",visual:"bars"},
 {name:"StoxSim Academy",href:"/academy",description:"Read public lessons with worked examples and sources.",visual:"news"},
 {name:"Financial calculators",href:"/calculators",description:"Work through SIP, risk, returns and trading costs.",visual:"bars"},
] as const;
