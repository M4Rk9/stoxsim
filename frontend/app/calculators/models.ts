type Field = { key: string; label: string; initial: number; min: number; max?: number; whole?: boolean };
const field = (key: string, label: string, initial: number, min = 0, whole = false, max?: number): Field =>
  ({ key, label, initial, min, whole, max });
const years = field("years", "Full years", 2, 1, true);
const annual = field("rate", "Annual nominal rate (%)", 10, 0);
const entry = field("entry", "Entry price (₹)", 250, 0.01);
const stop = field("stop", "Planned stop price (₹)", 240, 0.01);
const money = (value: number) => new Intl.NumberFormat("en-IN", {
  style: "currency", currency: "INR", maximumFractionDigits: 2,
}).format(value);
type Calculator = {
  slug: string; title: string; summary: string; method: string; example: string; lesson: string;
  fields: Field[]; solve: (values: Record<string, number>) => number; format: (value: number) => string;
};

export const calculators: Calculator[] = [
  {
    slug: "sip", title: "SIP calculator", summary: "Project equal monthly investments with deposits at month-end.",
    method: "Divide the annual nominal rate by 12 for the monthly rate r. For n months and deposit D, the future value is D × ((1 + r)ⁿ − 1) / r. At zero interest it is D × n. This assumes a steady nonnegative rate and excludes fees, tax and inflation.",
    example: "Twelve month-end deposits of ₹1,000 at 12% nominal annual growth reach ₹12,682.50. The last deposit earns no interest before the measurement date.",
    lesson: "regular-investing", fields: [field("deposit", "Monthly deposit (₹)", 1000, 0.01), annual, years],
    solve: ({ deposit, rate, years }) => rate === 0 ? deposit * years * 12 : deposit * Math.expm1(years * 12 * Math.log1p(rate / 1200)) / (rate / 1200),
    format: value => "Projected balance " + money(value),
  },
  {
    slug: "compound-interest", title: "Compound interest calculator", summary: "Estimate the ending balance of one deposit with interest reinvested annually.",
    method: "Multiply the principal by (1 + annual rate / 100) raised to the number of years. This model assumes a constant nonnegative rate, no later deposits or withdrawals, and no deductions for tax or fees.",
    example: "₹10,000 earning 10% grows to ₹11,000 after one year and ₹12,100 after two. The second year earns ₹100 on the first year’s interest.",
    lesson: "compound-growth", fields: [field("principal", "Initial principal (₹)", 10000, 0.01), annual, years],
    solve: ({ principal, rate, years }) => principal * (1 + rate / 100) ** years, format: value => "Ending balance " + money(value),
  },
  {
    slug: "cagr", title: "CAGR calculator", summary: "Find the equivalent annual growth rate between two balances with no external cash flows.",
    method: "Divide ending value by starting value, raise the ratio to the power 1 / years, then subtract 1. A decline produces a negative rate. Contributions and withdrawals require a cash-flow-aware measure.",
    example: "₹40,000 growing to ₹48,400 over two years has a 10% CAGR. The calculation uses endpoints and cannot reveal the largest loss along the way.",
    lesson: "compound-growth", fields: [field("start", "Starting value (₹)", 40000, 0.01), field("end", "Ending value (₹)", 48400), field("years", "Elapsed years", 2, 0.001)],
    solve: ({ start, end, years }) => 100 * ((end / start) ** (1 / years) - 1), format: value => "Annualised growth " + value.toFixed(2) + "%",
  },
  {
    slug: "position-sizing", title: "Position sizing calculator", summary: "Estimate the whole shares a fully funded long position can carry within a planned loss budget.",
    method: "Divide account equity × risk percentage / 100 by entry minus stop. Round down and cap the result at the whole shares your available cash can buy. Enter a stop below entry. Gaps, slippage and charges can increase the actual loss.",
    example: "₹1 lakh of equity and a 0.5% risk budget allow ₹500 of planned loss. With a ₹250 entry and ₹240 stop that allows 50 shares, or 32 if available cash is only ₹8,000.",
    lesson: "position-budget", fields: [field("equity", "Account equity (₹)", 100000, 0.01), field("cash", "Available cash (₹)", 8000), field("risk", "Risk budget (%)", 0.5, 0, false, 100), entry, stop],
    solve: ({ equity, cash, risk, entry, stop }) => {
      if (stop >= entry) throw new Error("For a long position, enter a stop below the entry price.");
      if (cash > equity) throw new Error("For this fully funded model, available cash cannot exceed equity.");
      return Math.floor(Math.min(cash / entry, equity * risk / 100 / (entry - stop)));
    }, format: value => value + " whole shares",
  },
  {
    slug: "risk-to-reward", title: "Risk-to-reward calculator", summary: "Compare the distances from entry to a planned stop and profit target on a long or short trade.",
    method: "Risk is the absolute distance from entry to stop. Reward is the distance from entry to target. Divide reward by risk to express the ratio as 1 to a multiple. The stop and target must be on opposite sides of entry. The ratio excludes costs and says nothing about win probability.",
    example: "Entry at ₹250, stop at ₹240 and target at ₹270 gives ₹10 of risk for ₹20 of potential reward, a 1 to 2 ratio.",
    lesson: "expectancy-after-costs", fields: [entry, stop, field("target", "Profit target (₹)", 270, 0.01)],
    solve: ({ entry, stop, target }) => {
      if (!((stop < entry && entry < target) || (target < entry && entry < stop))) throw new Error("Place the stop and target on opposite sides of entry.");
      return Math.abs((target - entry) / (entry - stop));
    }, format: value => "Risk to reward 1 : " + value.toFixed(2),
  },
  {
    slug: "trading-pnl", title: "Trading P&L calculator", summary: "Reconcile purchase and sale proceeds with the costs of a completed round trip.",
    method: "Subtract the buy price from the sell price, multiply by whole shares and subtract total costs for both legs. For a short trade enter the initial sale as the sell price and the later cover as the buy price. Supply actual charges or an estimate including any applicable taxes and borrowing costs.",
    example: "Buying 20 shares for ₹100 and selling for ₹105 produces ₹100 gross profit. With ₹24 of total costs, net profit is ₹76.",
    lesson: "orders-and-spreads", fields: [field("buy", "Buy price (₹)", 100, 0.01), field("sell", "Sell price (₹)", 105, 0.01), field("quantity", "Whole shares", 20, 1, true), field("cost", "Total round-trip costs (₹)", 24)],
    solve: ({ buy, sell, quantity, cost }) => (sell - buy) * quantity - cost, format: value => "Net P&L " + money(value),
  },
];

export function calculate(model: Calculator, inputs: Record<string, string>) {
  const values: Record<string, number> = {};
  for (const f of model.fields) {
    const raw = inputs[f.key]?.trim();
    const n = Number(raw);
    if (!raw || !Number.isFinite(n) || n < f.min || (f.max !== undefined && n > f.max) || (f.whole && !Number.isSafeInteger(n))) {
      throw new Error("Check " + f.label + ". Minimum " + f.min + (f.max !== undefined ? ", maximum " + f.max : "") + (f.whole ? ". Use a whole number." : "."));
    }
    values[f.key] = n;
  }
  const value = model.solve(values);
  if (!Number.isFinite(value) || Math.abs(value) > Number.MAX_SAFE_INTEGER) throw new Error("The result exceeds the supported range. Use smaller values.");
  return { value, values, message: model.format(value) };
}

export function evaluate(model: Calculator, inputs: Record<string, string>) {
  return calculate(model, inputs).message;
}

