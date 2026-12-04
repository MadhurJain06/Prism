import { useState } from 'react'
import {
  AlertCircle,
  ArrowDownToLine,
  BadgePercent,
  Check,
  ChevronRight,
  CircleDollarSign,
  Clock3,
  Plus,
  ReceiptText,
  Search,
  ShieldCheck,
  Trash2,
} from 'lucide-react'

type CartLine = {
  lineId: string
  productId: string
  categoryId: string
  quantity: string
  unitPriceMinor: string
}

type CreateQuoteRequest = {
  currencyCode: string
  customerId: string | null
  items: Array<{
    lineId: string
    productId: string
    categoryId: string | null
    quantity: number
    unitPriceMinor: number
  }>
}

type PromotionApplication = {
  promotionId: string
  totalDiscountMinor: number
  affectedLineIds: string[]
  lineDiscountAllocationsMinor: Record<string, number>
  orderLevelDiscountMinor: number
}

type EligibilityRejection = {
  promotionId: string
  eligible: false
  rejectionReasons: string[]
}

type RejectedPair = {
  firstPromotionId: string
  secondPromotionId: string
  reason: string
}

type QuoteResponse = {
  id: string
  currencyCode: string
  createdAt: string
  expiresAt: string
  ruleSetVersionId: string
  evaluatorVersion: string
  input: CreateQuoteRequest
  result: {
    currencyCode: string
    originalTotalMinor: number
    discountMinor: number
    finalTotalMinor: number
    orderLevelDiscountMinor: number
    lineDiscountAllocationsMinor: Record<string, number>
    selectedPromotions: PromotionApplication[]
  }
  explanations: {
    ineligiblePromotions: EligibilityRejection[]
    rejectedPairs: RejectedPair[]
    notSelected: Array<{ promotionId: string; reason: string }>
    visitedStates: number
    status: string
  }
}

type ApiError = { error?: string; message?: string }

const apiBase = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
const currencies = ['USD', 'INR', 'EUR', 'GBP', 'JPY']
const longMax = 9_223_372_036_854_775_807n

function newLine(): CartLine {
  return { lineId: crypto.randomUUID(), productId: '', categoryId: '', quantity: '1', unitPriceMinor: '' }
}

function formatMoney(minor: number, currency: string) {
  if (!Number.isSafeInteger(minor)) return `${String(minor)} minor units`

  try {
    const digits = new Intl.NumberFormat(undefined, { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2
    const amount = BigInt(minor)
    const divisor = 10n ** BigInt(digits)
    const whole = amount / divisor
    const fraction = (amount % divisor).toString().padStart(digits, '0')
    const formattedWhole = new Intl.NumberFormat(undefined, {
      style: 'currency',
      currency,
      maximumFractionDigits: 0,
    }).formatToParts(whole)

    if (digits === 0) return formattedWhole.map((part) => part.value).join('')
    const decimal = new Intl.NumberFormat(undefined, { minimumFractionDigits: 1 })
      .formatToParts(1.1).find((part) => part.type === 'decimal')?.value ?? '.'
    const lastNumberPart = formattedWhole.reduce((last, part, index) =>
      part.type === 'integer' || part.type === 'group' ? index : last, -1)

    return formattedWhole.map((part, index) => `${part.value}${index === lastNumberPart ? `${decimal}${fraction}` : ''}`).join('')
  } catch {
    return `${minor} ${currency} minor units`
  }
}

function humanize(value: string) {
  return value.toLowerCase().replaceAll('_', ' ')
}

async function readApiError(response: Response) {
  try {
    const error = await response.json() as ApiError
    return error.message || error.error || `Request failed (${response.status})`
  } catch {
    return `Request failed (${response.status})`
  }
}

function assertSafeQuoteAmounts(quote: QuoteResponse) {
  const amounts = [
    quote.result.originalTotalMinor,
    quote.result.discountMinor,
    quote.result.finalTotalMinor,
    quote.result.orderLevelDiscountMinor,
    ...Object.values(quote.result.lineDiscountAllocationsMinor),
    ...quote.result.selectedPromotions.flatMap((promotion) => [
      promotion.totalDiscountMinor,
      promotion.orderLevelDiscountMinor,
      ...Object.values(promotion.lineDiscountAllocationsMinor),
    ]),
  ]
  if (amounts.some((amount) => !Number.isSafeInteger(amount) || amount < 0)) {
    throw new Error('The quote contains a monetary amount outside the browser’s exact integer range.')
  }
}

function App() {
  const [customerId, setCustomerId] = useState('')
  const [currencyCode, setCurrencyCode] = useState('USD')
  const [lines, setLines] = useState<CartLine[]>([newLine()])
  const [quote, setQuote] = useState<QuoteResponse | null>(null)
  const [quoteId, setQuoteId] = useState('')
  const [busy, setBusy] = useState<'create' | 'retrieve' | null>(null)
  const [error, setError] = useState('')

  function updateLine(lineId: string, field: keyof Omit<CartLine, 'lineId'>, value: string) {
    setLines((current) => current.map((line) => line.lineId === lineId ? { ...line, [field]: value } : line))
  }

  async function createQuote(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    setQuote(null)

    if (!/^[A-Z]{3}$/.test(currencyCode)) {
      setError('Enter a three-letter uppercase ISO currency code.')
      return
    }
    try {
      new Intl.NumberFormat(undefined, { style: 'currency', currency: currencyCode })
    } catch {
      setError('Enter a supported ISO currency code.')
      return
    }

    const items: CreateQuoteRequest['items'] = []
    for (const [index, line] of lines.entries()) {
      if (!line.productId.trim()) {
        setError(`Add a product ID to line ${index + 1}.`)
        return
      }
      if (!/^\d+$/.test(line.quantity) || BigInt(line.quantity) < 1n || BigInt(line.quantity) > 2_147_483_647n) {
        setError(`Line ${index + 1} quantity must be a positive whole number.`)
        return
      }
      if (!/^\d+$/.test(line.unitPriceMinor)) {
        setError(`Line ${index + 1} price must be a nonnegative whole number of minor units.`)
        return
      }
      const price = BigInt(line.unitPriceMinor)
      if (price > longMax || price > BigInt(Number.MAX_SAFE_INTEGER)) {
        setError(`Line ${index + 1} price is outside the exact integer range supported by this browser.`)
        return
      }
      items.push({
        lineId: line.lineId,
        productId: line.productId.trim(),
        categoryId: line.categoryId.trim() || null,
        quantity: Number(line.quantity),
        unitPriceMinor: Number(price),
      })
    }

    setBusy('create')
    try {
      const body: CreateQuoteRequest = {
        currencyCode,
        customerId: customerId.trim() || null,
        items,
      }
      const response = await fetch(`${apiBase}/api/quotes`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      })
      if (!response.ok) throw new Error(await readApiError(response))
      const created = await response.json() as QuoteResponse
      assertSafeQuoteAmounts(created)
      setQuote(created)
      setQuoteId(created.id)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not create quote. Check the API connection and try again.')
    } finally {
      setBusy(null)
    }
  }

  async function retrieveQuote(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    setQuote(null)
    if (!quoteId.trim()) {
      setError('Enter a quote ID to retrieve.')
      return
    }
    setBusy('retrieve')
    try {
      const response = await fetch(`${apiBase}/api/quotes/${encodeURIComponent(quoteId.trim())}`)
      if (!response.ok) throw new Error(await readApiError(response))
      const retrieved = await response.json() as QuoteResponse
      assertSafeQuoteAmounts(retrieved)
      setQuote(retrieved)
      setCurrencyCode(retrieved.currencyCode)
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Could not retrieve this quote.')
    } finally {
      setBusy(null)
    }
  }

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <aside className="fixed inset-y-0 left-0 z-20 hidden w-[250px] flex-col border-r border-slate-200 bg-white px-5 py-6 lg:flex">
        <a href="#simulator" className="mb-12 flex items-center gap-3 px-1 text-slate-900 no-underline">
          <span className="grid size-9 place-items-center rounded-xl bg-blue-600 text-white"><span className="text-xl font-bold">P</span></span>
          <span className="text-[21px] font-semibold tracking-tight">prism<span className="text-blue-600">.</span></span>
        </a>
        <p className="mb-3 px-3 text-[10px] font-semibold uppercase tracking-[.16em] text-slate-400">Workspace</p>
        <div className="mb-8 flex items-center gap-3 rounded-xl border border-slate-200 p-3">
          <span className="grid size-9 place-items-center rounded-lg bg-blue-50 text-sm font-semibold text-blue-700">P3</span>
          <span className="min-w-0"><span className="block truncate text-sm font-semibold text-slate-800">Pricing engine</span><span className="block text-xs text-slate-500">Engineering workspace</span></span>
        </div>
        <p className="mb-3 px-3 text-[10px] font-semibold uppercase tracking-[.16em] text-slate-400">Tools</p>
        <div className="flex items-center gap-3 rounded-xl bg-blue-50 px-3 py-3 text-sm font-semibold text-blue-700">
          <CircleDollarSign size={18} strokeWidth={1.8} /><span>Pricing Simulator</span>
        </div>
        <div className="mt-auto rounded-xl border border-slate-200 bg-slate-50 p-4">
          <div className="mb-3 grid size-8 place-items-center rounded-lg bg-white text-blue-700 shadow-sm"><ShieldCheck size={16} /></div>
          <p className="mb-1 text-xs font-semibold text-slate-800">Authoritative pricing</p>
          <p className="m-0 text-xs leading-5 text-slate-500">Quotes are evaluated and saved by the Prism API.</p>
        </div>
      </aside>

      <main className="min-h-screen lg:ml-[250px]">
        <header className="sticky top-0 z-10 flex h-[66px] items-center justify-between border-b border-slate-200 bg-white/95 px-5 backdrop-blur-sm sm:px-8">
          <div className="flex items-center gap-2 text-sm"><span className="text-slate-400">Pricing</span><ChevronRight size={15} className="text-slate-300" /><span className="font-semibold text-slate-800">Simulator</span></div>
          <div className="hidden items-center gap-2 rounded-full border border-emerald-200 bg-emerald-50 px-3 py-1.5 text-xs font-medium text-emerald-700 sm:flex"><span className="size-1.5 rounded-full bg-emerald-500" />Pricing API</div>
        </header>

        <div className="mx-auto max-w-[1380px] px-4 py-7 sm:px-8 sm:py-9">
          <div className="mb-7 flex flex-col justify-between gap-5 sm:flex-row sm:items-end">
            <div>
              <p className="mb-2 flex items-center gap-2 text-xs font-semibold uppercase tracking-[.13em] text-blue-700"><BadgePercent size={15} /> Promotion and pricing engine</p>
              <h1 className="m-0 text-2xl font-semibold tracking-tight text-slate-900 sm:text-[30px]">Pricing simulator</h1>
              <p className="mb-0 mt-2 max-w-xl text-sm leading-6 text-slate-500">Build a cart and request an exact quote using the currently published promotion rules.</p>
            </div>
            <form onSubmit={retrieveQuote} className="flex w-full max-w-[440px] gap-2">
              <label className="relative min-w-0 flex-1">
                <span className="sr-only">Quote ID</span>
                <Search size={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                <input value={quoteId} onChange={(event) => setQuoteId(event.target.value)} placeholder="Retrieve quote by ID" className="field-input h-10 w-full pl-9" />
              </label>
              <button type="submit" disabled={busy !== null} className="button-secondary h-10 shrink-0 px-3">{busy === 'retrieve' ? 'Loading…' : 'Retrieve'}</button>
            </form>
          </div>

          {error && <div role="alert" className="mb-5 flex items-start gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800"><AlertCircle size={17} className="mt-0.5 shrink-0" /><span>{error}</span></div>}

          <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1.35fr)_minmax(370px,.85fr)]">
            <form onSubmit={createQuote} className="space-y-5">
              <section className="surface-card p-5 sm:p-6">
                <div className="mb-5 flex items-start justify-between gap-3">
                  <div><div className="mb-1 flex items-center gap-2"><span className="section-number">01</span><h2 className="m-0 text-base font-semibold">Quote details</h2></div><p className="mb-0 ml-9 text-sm text-slate-500">Customer eligibility is checked when the quote is evaluated.</p></div>
                  <ReceiptText size={19} className="mt-1 text-slate-400" />
                </div>
                <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_150px]">
                  <label className="field-label">Customer ID <span className="font-normal text-slate-400">Optional</span>
                    <input value={customerId} onChange={(event) => setCustomerId(event.target.value)} placeholder="e.g. customer-1048" className="field-input mt-2 h-11 w-full" />
                  </label>
                  <label className="field-label">Currency
                    <select value={currencyCode} onChange={(event) => setCurrencyCode(event.target.value)} className="field-input mt-2 h-11 w-full bg-white">
                      {currencies.map((currency) => <option key={currency} value={currency}>{currency}</option>)}
                    </select>
                  </label>
                </div>
              </section>

              <section className="surface-card overflow-hidden">
                <div className="flex flex-col justify-between gap-3 border-b border-slate-100 px-5 py-5 sm:flex-row sm:items-center sm:px-6">
                  <div><div className="mb-1 flex items-center gap-2"><span className="section-number">02</span><h2 className="m-0 text-base font-semibold">Cart items</h2></div><p className="mb-0 ml-9 text-sm text-slate-500">Prices are entered in integer minor units.</p></div>
                  <button type="button" onClick={() => setLines((current) => [...current, newLine()])} className="button-secondary h-9 self-start px-3 sm:self-auto"><Plus size={15} />Add item</button>
                </div>

                {lines.length === 0 ? (
                  <button type="button" onClick={() => setLines([newLine()])} className="m-5 flex w-[calc(100%-2.5rem)] flex-col items-center rounded-xl border border-dashed border-slate-300 px-5 py-9 text-sm text-slate-500 hover:border-blue-300 hover:bg-blue-50/40">
                    <Plus size={19} className="mb-2 text-blue-600" /><span className="font-medium text-slate-700">Add the first cart item</span><span className="mt-1 text-xs">Empty carts can also be quoted.</span>
                  </button>
                ) : (
                  <div>
                    <div className="hidden grid-cols-[minmax(140px,1.1fr)_minmax(130px,1fr)_90px_145px_36px] gap-3 bg-slate-50/70 px-6 py-2.5 text-[10px] font-semibold uppercase tracking-wider text-slate-400 md:grid">
                      <span>Product ID</span><span>Category ID</span><span>Quantity</span><span>Unit price (minor)</span><span />
                    </div>
                    <div className="divide-y divide-slate-100">
                      {lines.map((line, index) => (
                        <div key={line.lineId} className="grid gap-3 px-5 py-4 md:grid-cols-[minmax(140px,1.1fr)_minmax(130px,1fr)_90px_145px_36px] md:items-end md:px-6">
                          <label className="field-label">Product ID<input value={line.productId} onChange={(event) => updateLine(line.lineId, 'productId', event.target.value)} placeholder="Product identifier" className="field-input mt-1.5 h-10 w-full" /></label>
                          <label className="field-label">Category ID <span className="font-normal text-slate-400">Optional</span><input value={line.categoryId} onChange={(event) => updateLine(line.lineId, 'categoryId', event.target.value)} placeholder="Category identifier" className="field-input mt-1.5 h-10 w-full" /></label>
                          <label className="field-label">Quantity<input inputMode="numeric" value={line.quantity} onChange={(event) => updateLine(line.lineId, 'quantity', event.target.value)} className="field-input mt-1.5 h-10 w-full" /></label>
                          <label className="field-label">Unit price (minor)<input inputMode="numeric" value={line.unitPriceMinor} onChange={(event) => updateLine(line.lineId, 'unitPriceMinor', event.target.value)} placeholder="0" className="field-input mt-1.5 h-10 w-full" /></label>
                          <button type="button" onClick={() => setLines((current) => current.filter((item) => item.lineId !== line.lineId))} aria-label={`Remove cart item ${index + 1}`} className="grid size-9 place-items-center justify-self-end rounded-lg text-slate-400 hover:bg-rose-50 hover:text-rose-600 md:mb-0.5"><Trash2 size={16} /></button>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                <div className="flex flex-col justify-between gap-3 border-t border-slate-100 bg-slate-50/50 px-5 py-4 sm:flex-row sm:items-center sm:px-6">
                  <p className="m-0 flex items-center gap-2 text-xs leading-5 text-slate-500"><ShieldCheck size={15} className="shrink-0 text-slate-400" />Promotion compatibility and totals are calculated by the API.</p>
                  <button type="submit" disabled={busy !== null} className="button-primary h-11 w-full sm:w-auto sm:min-w-[160px]">{busy === 'create' ? 'Calculating quote…' : <>Calculate quote <ChevronRight size={16} /></>}</button>
                </div>
              </section>
            </form>

            <section className="surface-card min-h-[440px] overflow-hidden">
              {quote ? (
                <div>
                  <div className="border-b border-slate-100 px-5 py-5 sm:px-6">
                    <div className="mb-4 flex items-center justify-between gap-3">
                      <div className="flex items-center gap-2 text-sm font-semibold text-slate-800"><span className="grid size-8 place-items-center rounded-lg bg-emerald-50 text-emerald-700"><Check size={16} /></span>Quote ready</div>
                      <span className="rounded-full bg-slate-100 px-2.5 py-1 text-[11px] font-medium text-slate-600">{quote.result.currencyCode}</span>
                    </div>
                    <p className="mb-1 text-[11px] font-medium uppercase tracking-wider text-slate-400">Quote ID</p>
                    <button type="button" onClick={() => setQuoteId(quote.id)} className="break-all text-left font-mono text-xs text-blue-700 hover:underline">{quote.id}</button>
                    <div className="mt-4 grid gap-2 rounded-lg bg-slate-50 px-3.5 py-3 text-xs sm:grid-cols-2">
                      <div><span className="text-slate-400">Rule set </span><span className="font-mono text-slate-700">{quote.ruleSetVersionId}</span></div>
                      <div><span className="text-slate-400">Evaluator </span><span className="font-medium text-slate-700">{quote.evaluatorVersion}</span></div>
                    </div>
                  </div>

                  <div className="space-y-3 px-5 py-5 sm:px-6">
                    <MoneyRow label="Original total" value={quote.result.originalTotalMinor} currency={quote.currencyCode} />
                    <MoneyRow label="Total discount" value={quote.result.discountMinor} currency={quote.currencyCode} tone="green" />
                    {quote.result.orderLevelDiscountMinor > 0 && <MoneyRow label="Includes order-level discount" value={quote.result.orderLevelDiscountMinor} currency={quote.currencyCode} subtle />}
                    <div className="my-4 border-t border-dashed border-slate-200" />
                    <div className="flex items-end justify-between gap-3"><span className="text-sm font-semibold text-slate-700">Final total</span><span className="text-[25px] font-semibold tracking-tight text-slate-900">{formatMoney(quote.result.finalTotalMinor, quote.currencyCode)}</span></div>
                  </div>

                  <div className="border-t border-slate-100 px-5 py-5 sm:px-6">
                    <div className="mb-3 flex items-center justify-between"><h3 className="m-0 text-sm font-semibold text-slate-800">Promotion decisions</h3><span className="text-xs text-slate-400">{quote.result.selectedPromotions?.length ?? 0} applied</span></div>
                    {quote.result.selectedPromotions?.length ? <div className="space-y-2">
                      {quote.result.selectedPromotions.map((promotion) => <div key={promotion.promotionId} className="flex items-start justify-between gap-3 rounded-lg border border-emerald-100 bg-emerald-50/50 px-3 py-2.5">
                        <div className="flex min-w-0 items-start gap-2"><Check size={15} className="mt-0.5 shrink-0 text-emerald-700" /><div className="min-w-0"><p className="mb-0 truncate font-mono text-[11px] text-slate-700">{promotion.promotionId}</p><p className="mb-0 mt-1 text-[11px] text-slate-500">{promotion.affectedLineIds.length ? `Affects ${promotion.affectedLineIds.join(', ')}` : 'Order-level application'}</p></div></div>
                        <span className="shrink-0 rounded-full bg-white px-2 py-1 text-[10px] font-medium text-emerald-700">Applied</span>
                      </div>)}
                    </div> : <p className="mb-0 rounded-lg bg-slate-50 px-3 py-3 text-xs leading-5 text-slate-500">No promotion was selected for this cart.</p>}
                    <DecisionDetails quote={quote} />
                  </div>

                  <div className="flex items-center gap-2 border-t border-slate-100 px-5 py-3 text-[11px] text-slate-400 sm:px-6"><Clock3 size={14} />Created {new Date(quote.createdAt).toLocaleString()} · expires {new Date(quote.expiresAt).toLocaleString()}</div>
                </div>
              ) : (
                <div className="flex min-h-[440px] flex-col items-center justify-center px-8 py-12 text-center">
                  <span className="mb-4 grid size-14 place-items-center rounded-2xl border border-blue-100 bg-blue-50 text-blue-700"><ReceiptText size={24} strokeWidth={1.7} /></span>
                  <h2 className="mb-2 text-base font-semibold text-slate-800">Your quote will appear here</h2>
                  <p className="mb-0 max-w-[260px] text-sm leading-6 text-slate-500">Add cart items and calculate a quote to see the backend’s pricing result and rule explanations.</p>
                  <div className="mt-6 flex items-center gap-2 rounded-full border border-slate-200 px-3 py-1.5 text-[11px] text-slate-500"><ArrowDownToLine size={13} />No local price estimates</div>
                </div>
              )}
            </section>
          </div>

          <footer className="mt-7 flex flex-col justify-between gap-2 border-t border-slate-200 pt-4 text-xs text-slate-400 sm:flex-row"><span>Prism · Promotion and Pricing Engine</span><span>Prices are submitted in minor currency units.</span></footer>
        </div>
      </main>
    </div>
  )
}

function MoneyRow({ label, value, currency, tone, subtle }: { label: string; value: number; currency: string; tone?: 'green'; subtle?: boolean }) {
  return <div className={`flex items-center justify-between gap-3 ${subtle ? 'text-xs' : 'text-sm'}`}><span className={subtle ? 'text-slate-400' : 'text-slate-500'}>{label}</span><span className={`font-medium ${tone === 'green' ? 'text-emerald-700' : 'text-slate-700'}`}>{tone === 'green' ? '−' : ''}{formatMoney(value, currency)}</span></div>
}

function DecisionDetails({ quote }: { quote: QuoteResponse }) {
  const { ineligiblePromotions = [], rejectedPairs = [], notSelected = [] } = quote.explanations ?? {}
  const count = ineligiblePromotions.length + rejectedPairs.length + notSelected.length
  if (count === 0) return null

  return <details className="mt-4 rounded-lg border border-slate-200">
    <summary className="cursor-pointer list-none px-3 py-2.5 text-xs font-medium text-slate-600">View rejected and non-selected rules <span className="ml-1 text-slate-400">({count})</span></summary>
    <div className="space-y-3 border-t border-slate-100 px-3 py-3">
      {ineligiblePromotions.map((item) => <div key={`ineligible-${item.promotionId}`} className="flex items-start gap-2 text-xs"><AlertCircle size={14} className="mt-0.5 shrink-0 text-amber-600" /><div><p className="mb-1 font-mono text-slate-700">{item.promotionId}</p><p className="m-0 text-slate-500">{item.rejectionReasons.map(humanize).join(', ')}</p></div></div>)}
      {notSelected.map((item) => <div key={`not-selected-${item.promotionId}`} className="flex items-start gap-2 text-xs"><span className="mt-0.5 size-3.5 shrink-0 rounded-full border border-slate-300" /><div><p className="mb-1 font-mono text-slate-700">{item.promotionId}</p><p className="m-0 text-slate-500">{humanize(item.reason)}</p></div></div>)}
      {rejectedPairs.map((pair) => <div key={`${pair.firstPromotionId}-${pair.secondPromotionId}-${pair.reason}`} className="flex items-start gap-2 text-xs"><ShieldCheck size={14} className="mt-0.5 shrink-0 text-slate-400" /><p className="m-0 break-words text-slate-500"><span className="font-mono text-slate-700">{pair.firstPromotionId.slice(0, 8)} · {pair.secondPromotionId.slice(0, 8)}</span> — {humanize(pair.reason)}</p></div>)}
    </div>
  </details>
}

export default App
