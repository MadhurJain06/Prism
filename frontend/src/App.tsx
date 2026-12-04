import { useEffect, useRef, useState } from 'react'
import {
  AlertCircle,
  AlertTriangle,
  ArrowDownToLine,
  BadgePercent,
  Check,
  ChevronDown,
  ChevronRight,
  CircleDollarSign,
  Clock3,
  Copy,
  CopyPlus,
  Minus,
  History,
  Plus,
  ReceiptText,
  Search,
  ShieldCheck,
  Sparkles,
  Trash2,
} from 'lucide-react'

type CartLine = {
  lineId: string
  productId: string
  categoryId: string
  quantity: string
  /** Major-unit price as typed, e.g. "19.99". Converted to minor units with majorToMinor. */
  unitPrice: string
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

type ApiErrorBody = { error?: string; message?: string }

type CartFormState = { customerId: string; currencyCode: string; lines: CartLine[] }

/** The quote on screen plus the fingerprint of the cart that produced it (null = read-only). */
type DisplayedQuote = { quote: QuoteResponse; fingerprint: string | null }

type HealthStatus = 'checking' | 'online' | 'offline'

const apiBase = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
const currencies = ['USD', 'INR', 'EUR', 'GBP', 'JPY']
const longMax = 9_223_372_036_854_775_807n
const MAX_QUANTITY = 2_147_483_647n
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const HEALTH_POLL_MS = 30_000
const EXPIRY_WARNING_MS = 2 * 60 * 1000

function newLine(): CartLine {
  return { lineId: crypto.randomUUID(), productId: '', categoryId: '', quantity: '1', unitPrice: '' }
}

/** Sample cart, defined in minor units and converted to the selected currency's major units. */
const sampleItems = [
  { productId: 'tee-classic', categoryId: 'apparel', quantity: 2, unitPriceMinor: 2500 },
  { productId: 'mug-ceramic', categoryId: 'home', quantity: 3, unitPriceMinor: 1299 },
  { productId: 'hoodie-zip', categoryId: 'apparel', quantity: 1, unitPriceMinor: 5999 },
]

/* ---------- Money: integer minor units, string/BigInt only (no floats) ---------- */

function currencyDigits(currency: string) {
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency }).resolvedOptions().maximumFractionDigits ?? 2
  } catch {
    return 2
  }
}

function currencySymbol(currency: string) {
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' })
      .formatToParts(0).find((part) => part.type === 'currency')?.value ?? currency
  } catch {
    return currency
  }
}

type PriceParse = { ok: true; minor: bigint } | { ok: false; error: string }

/** "19.99" → 1999n using string arithmetic. Rejects negatives, garbage, extra decimals and unsafe values. */
function majorToMinor(input: string, currency: string): PriceParse {
  const value = input.trim()
  const digits = currencyDigits(currency)
  if (!value) return { ok: false, error: 'Enter a price.' }
  const match = /^(\d+)(?:\.(\d+))?$/.exec(value)
  if (!match) return { ok: false, error: digits === 0 ? 'Enter a nonnegative whole number, e.g. 500.' : 'Enter a nonnegative price, e.g. 19.99.' }
  const fraction = match[2] ?? ''
  if (fraction.length > digits) {
    return { ok: false, error: digits === 0 ? `${currency} has no minor unit. Enter a whole number.` : `${currency} allows at most ${digits} decimal place${digits === 1 ? '' : 's'}.` }
  }
  const minor = BigInt(match[1]) * 10n ** BigInt(digits) + BigInt(fraction.padEnd(digits, '0') || '0')
  if (minor > BigInt(Number.MAX_SAFE_INTEGER) || minor > longMax) return { ok: false, error: 'This price is too large to be represented exactly.' }
  return { ok: true, minor }
}

/** 1999 → "19.99" (USD), 500 → "500" (JPY). */
function minorToMajor(minor: number | bigint, currency: string) {
  const amount = BigInt(minor)
  const digits = currencyDigits(currency)
  if (digits === 0) return amount.toString()
  const divisor = 10n ** BigInt(digits)
  return `${amount / divisor}.${(amount % divisor).toString().padStart(digits, '0')}`
}

function formatMoney(minor: number | bigint, currency: string) {
  if (typeof minor === 'number' && !Number.isSafeInteger(minor)) return `${String(minor)} minor units`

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

/* ---------- API errors (Phase 1.6) ---------- */

class ApiError extends Error {
  readonly status: number
  readonly code?: string

  constructor(status: number, message: string, code?: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

async function readApiError(response: Response) {
  try {
    const body = await response.json() as ApiErrorBody
    return new ApiError(response.status, body.message || body.error || `Request failed (${response.status})`, body.error)
  } catch {
    return new ApiError(response.status, `Request failed (${response.status})`)
  }
}

const optimizerMessages: Record<string, string> = {
  UNRESOLVED_PRIORITY: 'Unresolved priority — configure a priority direction',
  PRICING_SEARCH_BUDGET_EXCEEDED: 'Pricing search budget exceeded — too many promotion combinations to evaluate exactly',
}

function describeError(error: unknown) {
  if (error instanceof ApiError) {
    switch (error.status) {
      case 503: return 'No published rule set is active. Publish rules before requesting quotes.'
      case 422: {
        if (!error.code) return 'Pricing could not be completed exactly.'
        const text = optimizerMessages[error.code] ?? humanize(error.code)
        return text.charAt(0).toUpperCase() + text.slice(1)
      }
      case 404: return 'No quote with this ID.'
      case 400: return error.message
      case 502:
      case 504: return 'Can’t reach the Prism API.'
      default: return error.message
    }
  }
  // fetch() rejects with a TypeError when the request never reaches a server.
  if (error instanceof TypeError) return 'Can’t reach the Prism API.'
  return error instanceof Error ? error.message : 'Something went wrong. Try again.'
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

/* ---------- Stale detection and form refill (Phase 1.1, 1.2) ---------- */

/** "007" → "7"; anything that is not plain digits is kept verbatim. */
function canonicalDigits(value: string) {
  const trimmed = value.trim()
  return /^\d+$/.test(trimmed) ? BigInt(trimmed).toString() : trimmed
}

/** Normalised JSON of the request a form would send: equal fingerprints mean the same cart. */
function cartFingerprint(form: CartFormState) {
  return JSON.stringify({
    currencyCode: form.currencyCode,
    customerId: form.customerId.trim() || null,
    items: form.lines.map((line) => ({
      lineId: line.lineId,
      productId: line.productId.trim(),
      categoryId: line.categoryId.trim() || null,
      quantity: canonicalDigits(line.quantity),
      unitPriceMinor: (() => {
        const parsed = majorToMinor(line.unitPrice, form.currencyCode)
        return parsed.ok ? parsed.minor.toString() : `invalid:${line.unitPrice.trim()}`
      })(),
    })),
  })
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isSafeWholeNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
}

/** Rebuilds the form from a stored quote's input, or null if the input is missing/malformed. */
function formFromQuoteInput(input: unknown): CartFormState | null {
  if (!isRecord(input) || !Array.isArray(input.items)) return null
  const { currencyCode, customerId } = input
  if (typeof currencyCode !== 'string' || !/^[A-Z]{3}$/.test(currencyCode)) return null
  if (customerId != null && typeof customerId !== 'string') return null

  const lines: CartLine[] = []
  const seen = new Set<string>()
  for (const item of input.items) {
    if (!isRecord(item)) return null
    const { lineId, productId, categoryId, quantity, unitPriceMinor } = item
    if (typeof lineId !== 'string' || !lineId || seen.has(lineId)) return null
    if (typeof productId !== 'string') return null
    if (categoryId != null && typeof categoryId !== 'string') return null
    if (!isSafeWholeNumber(quantity) || quantity < 1 || !isSafeWholeNumber(unitPriceMinor)) return null
    seen.add(lineId)
    lines.push({
      lineId,
      productId,
      categoryId: categoryId ?? '',
      quantity: String(quantity),
      unitPrice: minorToMajor(unitPriceMinor, currencyCode),
    })
  }
  return { customerId: customerId ?? '', currencyCode, lines }
}

/* ---------- Hooks (Phase 1.3, 1.4) ---------- */

/** Polls GET /api/health on mount and every 30 s, pausing while the tab is hidden. */
function useHealth() {
  const [health, setHealth] = useState<{ status: HealthStatus; lastChecked: Date | null }>({ status: 'checking', lastChecked: null })

  useEffect(() => {
    let disposed = false
    let timer: number | undefined
    let controller: AbortController | undefined

    async function check() {
      controller?.abort()
      const current = new AbortController()
      controller = current
      const timeout = window.setTimeout(() => current.abort(), 5000)
      let status: HealthStatus = 'offline'
      try {
        const response = await fetch(`${apiBase}/api/health`, { signal: current.signal, cache: 'no-store' })
        if (response.ok) status = (await response.json() as { status?: string }).status === 'UP' ? 'online' : 'offline'
      } catch {
        status = 'offline'
      } finally {
        window.clearTimeout(timeout)
      }
      if (!disposed && controller === current) setHealth({ status, lastChecked: new Date() })
    }

    function start() {
      void check()
      window.clearInterval(timer)
      timer = window.setInterval(() => void check(), HEALTH_POLL_MS)
    }

    function onVisibilityChange() {
      if (document.hidden) window.clearInterval(timer)
      else start()
    }

    if (!document.hidden) start()
    document.addEventListener('visibilitychange', onVisibilityChange)
    return () => {
      disposed = true
      controller?.abort()
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', onVisibilityChange)
    }
  }, [])

  return health
}

/** Current time, re-rendering every `intervalMs` while mounted. */
function useNow(intervalMs = 1000) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs)
    return () => window.clearInterval(timer)
  }, [intervalMs])
  return now
}

/* ---------- Recent quotes (Phase 3.7) ---------- */

type RecentQuote = {
  id: string
  createdAt: string
  expiresAt: string
  currencyCode: string
  finalTotalMinor: number
  customerId: string | null
}

const RECENT_QUOTES_KEY = 'prism.recentQuotes'
const RECENT_QUOTES_LIMIT = 10

function isRecentQuote(value: unknown): value is RecentQuote {
  if (!isRecord(value)) return false
  return typeof value.id === 'string' && uuidPattern.test(value.id)
    && typeof value.createdAt === 'string' && typeof value.expiresAt === 'string'
    && typeof value.currencyCode === 'string' && /^[A-Z]{3}$/.test(value.currencyCode)
    && isSafeWholeNumber(value.finalTotalMinor)
    && (value.customerId === null || typeof value.customerId === 'string')
}

/** localStorage may be unavailable, full, or hold anything: always treat it as possibly empty. */
function readRecentQuotes(): RecentQuote[] {
  try {
    const parsed: unknown = JSON.parse(window.localStorage.getItem(RECENT_QUOTES_KEY) ?? '[]')
    return Array.isArray(parsed) ? parsed.filter(isRecentQuote).slice(0, RECENT_QUOTES_LIMIT) : []
  } catch {
    return []
  }
}

function writeRecentQuotes(entries: RecentQuote[]) {
  try {
    if (entries.length) window.localStorage.setItem(RECENT_QUOTES_KEY, JSON.stringify(entries))
    else window.localStorage.removeItem(RECENT_QUOTES_KEY)
  } catch {
    // Storage blocked or full: the list simply is not remembered.
  }
}

/** The last 10 quotes created or retrieved in this browser, newest first. */
function useRecentQuotes() {
  const [entries, setEntries] = useState<RecentQuote[]>(readRecentQuotes)

  useEffect(() => {
    // Keep several open tabs in sync.
    const onStorage = (event: StorageEvent) => {
      if (event.key === null || event.key === RECENT_QUOTES_KEY) setEntries(readRecentQuotes())
    }
    window.addEventListener('storage', onStorage)
    return () => window.removeEventListener('storage', onStorage)
  }, [])

  function add(quote: QuoteResponse) {
    const entry: RecentQuote = {
      id: quote.id,
      createdAt: quote.createdAt,
      expiresAt: quote.expiresAt,
      currencyCode: quote.currencyCode,
      finalTotalMinor: quote.result.finalTotalMinor,
      customerId: typeof quote.input?.customerId === 'string' ? quote.input.customerId : null,
    }
    const next = [entry, ...readRecentQuotes().filter((item) => item.id !== entry.id)].slice(0, RECENT_QUOTES_LIMIT)
    writeRecentQuotes(next)
    setEntries(next)
  }

  function clear() {
    writeRecentQuotes([])
    setEntries([])
  }

  return { entries, add, clear }
}

function relativeTime(iso: string, now: number) {
  const time = Date.parse(iso)
  if (Number.isNaN(time)) return ''
  const seconds = Math.round((time - now) / 1000)
  const format = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' })
  if (Math.abs(seconds) < 60) return 'just now'
  const minutes = Math.round(seconds / 60)
  if (Math.abs(minutes) < 60) return format.format(minutes, 'minute')
  const hours = Math.round(minutes / 60)
  if (Math.abs(hours) < 24) return format.format(hours, 'hour')
  return format.format(Math.round(hours / 24), 'day')
}

function App() {
  const health = useHealth()
  const [customerId, setCustomerId] = useState('')
  const [currencyCode, setCurrencyCode] = useState('USD')
  const [lines, setLines] = useState<CartLine[]>(() => [newLine()])
  const [displayed, setDisplayed] = useState<DisplayedQuote | null>(null)
  const [quoteId, setQuoteId] = useState('')
  const [busy, setBusy] = useState<'create' | 'retrieve' | null>(null)
  const [error, setError] = useState('')
  const [toast, setToast] = useState('')
  const recentQuotes = useRecentQuotes()
  /** Line whose Product ID should receive focus after the next render (set by Duplicate). */
  const focusLineRef = useRef<string | null>(null)

  const quote = displayed?.quote ?? null
  const readOnly = displayed !== null && displayed.fingerprint === null
  const stale = displayed !== null && displayed.fingerprint !== null
    && displayed.fingerprint !== cartFingerprint({ customerId, currencyCode, lines })
  const currencyOptions = currencies.includes(currencyCode) ? currencies : [...currencies, currencyCode]
  // Plain qty × unit price per row (BigInt). No discounts here: those come only from the API.
  const lineSubtotals = new Map(lines.map((line) => [line.lineId, lineSubtotal(line, currencyCode)]))
  const cartSubtotal = [...lineSubtotals.values()].every((value) => value !== null)
    ? [...lineSubtotals.values()].reduce<bigint>((sum, value) => sum + (value ?? 0n), 0n)
    : null

  function updateLine(lineId: string, field: keyof Omit<CartLine, 'lineId'>, value: string) {
    setLines((current) => current.map((line) => line.lineId === lineId ? { ...line, [field]: value } : line))
  }

  /** −/+ on a quantity, in BigInt and clamped to 1…2,147,483,647. Invalid text resets to 1. */
  function stepQuantity(lineId: string, delta: 1n | -1n) {
    setLines((current) => current.map((line) => {
      if (line.lineId !== lineId) return line
      const quantity = line.quantity.trim()
      if (!/^\d+$/.test(quantity)) return { ...line, quantity: '1' }
      const next = BigInt(quantity) + delta
      const clamped = next < 1n ? 1n : next > MAX_QUANTITY ? MAX_QUANTITY : next
      return { ...line, quantity: clamped.toString() }
    }))
  }

  /** Copies a line (new lineId) directly below the original and moves focus to the copy. */
  function duplicateLine(lineId: string) {
    const copyId = crypto.randomUUID()
    setLines((current) => current.flatMap((line) => line.lineId === lineId ? [line, { ...line, lineId: copyId }] : [line]))
    focusLineRef.current = copyId
  }

  useEffect(() => {
    if (!focusLineRef.current) return
    document.getElementById(`product-${focusLineRef.current}`)?.focus()
    focusLineRef.current = null
  }, [lines])

  /** Fills the form only; it never submits. */
  function loadSampleCart() {
    setLines(sampleItems.map((item) => ({
      lineId: crypto.randomUUID(),
      productId: item.productId,
      categoryId: item.categoryId,
      quantity: String(item.quantity),
      unitPrice: minorToMajor(item.unitPriceMinor, currencyCode),
    })))
  }

  useEffect(() => {
    if (!toast) return
    const timer = window.setTimeout(() => setToast(''), 2500)
    return () => window.clearTimeout(timer)
  }, [toast])

  async function copyQuoteId(id: string) {
    try {
      await navigator.clipboard.writeText(id)
      setToast('Quote ID copied')
      return
    } catch {
      // Clipboard API unavailable or blocked (e.g. insecure context): fall back below.
    }
    const textarea = document.createElement('textarea')
    textarea.value = id
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.select()
    const copied = document.execCommand('copy')
    textarea.remove()
    setToast(copied ? 'Quote ID copied' : 'Couldn’t copy — select the ID and copy it manually')
  }

  async function createQuote(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    setDisplayed(null)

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
      const quantity = line.quantity.trim()
      if (!line.productId.trim()) {
        setError(`Add a product ID to line ${index + 1}.`)
        return
      }
      if (!/^\d+$/.test(quantity) || BigInt(quantity) < 1n || BigInt(quantity) > MAX_QUANTITY) {
        setError(`Line ${index + 1} quantity must be a positive whole number.`)
        return
      }
      const price = majorToMinor(line.unitPrice, currencyCode)
      if (!price.ok) {
        setError(`Line ${index + 1} price: ${price.error}`)
        return
      }
      items.push({
        lineId: line.lineId,
        productId: line.productId.trim(),
        categoryId: line.categoryId.trim() || null,
        quantity: Number(quantity),
        // Safe: majorToMinor rejects anything above Number.MAX_SAFE_INTEGER.
        unitPriceMinor: Number(price.minor),
      })
    }

    const fingerprint = cartFingerprint({ customerId, currencyCode, lines })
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
      if (!response.ok) throw await readApiError(response)
      const created = await response.json() as QuoteResponse
      assertSafeQuoteAmounts(created)
      setDisplayed({ quote: created, fingerprint })
      setQuoteId(created.id)
      recentQuotes.add(created)
    } catch (reason) {
      setError(describeError(reason))
    } finally {
      setBusy(null)
    }
  }

  async function retrieveQuote(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    const id = quoteId.trim()
    if (!id) {
      setError('Enter a quote ID to retrieve.')
      return
    }
    if (!uuidPattern.test(id)) {
      setError('Enter a valid quote ID (a UUID).')
      return
    }
    await loadQuote(id)
  }

  /** Opens a quote from the Recent quotes panel through the same GET path as the lookup. */
  function openRecentQuote(id: string) {
    setError('')
    setQuoteId(id)
    document.querySelector('[aria-label="Quote result"]')?.scrollIntoView({ block: 'nearest' })
    void loadQuote(id)
  }

  async function loadQuote(id: string) {
    setDisplayed(null)
    setBusy('retrieve')
    try {
      const response = await fetch(`${apiBase}/api/quotes/${encodeURIComponent(id)}`)
      if (!response.ok) throw await readApiError(response)
      const retrieved = await response.json() as QuoteResponse
      assertSafeQuoteAmounts(retrieved)
      const form = formFromQuoteInput(retrieved.input)
      if (form) {
        setCustomerId(form.customerId)
        setCurrencyCode(form.currencyCode)
        setLines(form.lines)
      }
      setDisplayed({ quote: retrieved, fingerprint: form ? cartFingerprint(form) : null })
      setQuoteId(retrieved.id)
      recentQuotes.add(retrieved)
    } catch (reason) {
      setError(describeError(reason))
    } finally {
      setBusy(null)
    }
  }

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <aside className="fixed inset-y-0 left-0 z-20 hidden w-[250px] flex-col border-r border-slate-200 bg-white px-5 py-6 lg:flex">
        <a href="#simulator" className="mb-12 flex items-center gap-3 px-1 text-slate-900 no-underline">
          <PrismMark className="size-9" />
          <span className="text-[21px] font-semibold tracking-tight">prism<span className="text-blue-600">.</span></span>
        </a>
        <nav aria-label="Main">
          <p className="mb-3 px-3 text-[10px] font-semibold uppercase tracking-[.16em] text-slate-400">Pricing</p>
          <a href="#simulator" aria-current="page" className="flex items-center gap-3 rounded-xl bg-blue-50 px-3 py-3 text-sm font-semibold text-blue-700 no-underline">
            <CircleDollarSign size={18} strokeWidth={1.8} /><span>Simulator</span>
          </a>
          <a href="#recent-quotes" className="mt-1 flex items-center gap-3 rounded-xl px-3 py-3 text-sm font-medium text-slate-600 no-underline hover:bg-slate-50 hover:text-slate-900">
            <History size={18} strokeWidth={1.8} /><span>Recent quotes</span>
            {recentQuotes.entries.length > 0 && <span className="ml-auto rounded-full bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-500">{recentQuotes.entries.length}</span>}
          </a>
        </nav>
        <div className="mt-auto rounded-xl border border-slate-200 bg-slate-50 p-4">
          <div className="mb-3 grid size-8 place-items-center rounded-lg bg-white text-blue-700 shadow-sm"><ShieldCheck size={16} /></div>
          <p className="mb-1 text-xs font-semibold text-slate-800">Authoritative pricing</p>
          <p className="m-0 text-xs leading-5 text-slate-500">Quotes are evaluated and saved by the Prism API.</p>
        </div>
      </aside>

      <main id="simulator" className="min-h-screen lg:ml-[250px]">
        <header className="sticky top-0 z-10 flex h-[66px] items-center justify-between gap-3 border-b border-slate-200 bg-white/95 px-5 backdrop-blur-sm sm:px-8">
          <div className="flex items-center gap-2 text-sm"><span className="text-slate-400">Pricing</span><ChevronRight size={15} className="text-slate-300" /><span className="font-semibold text-slate-800">Simulator</span></div>
          <HealthPill status={health.status} lastChecked={health.lastChecked} />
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
                <input value={quoteId} onChange={(event) => setQuoteId(event.target.value)} placeholder="Retrieve quote by ID" className="field-input h-10 w-full pl-9!" />
              </label>
              <button type="submit" disabled={busy !== null} className="button-secondary h-10 shrink-0 px-3">{busy === 'retrieve' ? 'Loading…' : 'Retrieve'}</button>
            </form>
          </div>

          <RecentQuotes idPrefix="recent-quotes-mobile" className="mb-5 lg:hidden" entries={recentQuotes.entries} activeId={quote?.id ?? null} disabled={busy !== null} onOpen={openRecentQuote} onClear={recentQuotes.clear} />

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
                      {currencyOptions.map((currency) => <option key={currency} value={currency}>{currency}</option>)}
                    </select>
                  </label>
                </div>
              </section>

              <section className="surface-card overflow-hidden">
                <div className="flex flex-col justify-between gap-3 border-b border-slate-100 px-5 py-5 sm:flex-row sm:items-center sm:px-6">
                  <div><div className="mb-1 flex items-center gap-2"><span className="section-number">02</span><h2 className="m-0 text-base font-semibold">Cart items</h2></div><p className="mb-0 ml-9 text-sm text-slate-500">Enter prices in {currencyCode}; they are sent as integer minor units.</p></div>
                  <div className="flex shrink-0 gap-2 self-start whitespace-nowrap sm:self-auto">
                    <button type="button" onClick={loadSampleCart} title="Fills the form with three sample lines. Discounts depend on the published rule set." className="button-secondary h-9 px-3"><Sparkles size={15} />Load sample cart</button>
                    <button type="button" onClick={() => setLines((current) => [...current, newLine()])} className="button-secondary h-9 px-3"><Plus size={15} />Add item</button>
                  </div>
                </div>

                {lines.length === 0 ? (
                  <button type="button" onClick={() => setLines([newLine()])} className="m-5 flex w-[calc(100%-2.5rem)] flex-col items-center rounded-xl border border-dashed border-slate-300 px-5 py-9 text-sm text-slate-500 hover:border-blue-300 hover:bg-blue-50/40">
                    <Plus size={19} className="mb-2 text-blue-600" /><span className="font-medium text-slate-700">Add the first cart item</span><span className="mt-1 text-xs">Empty carts can also be quoted.</span>
                  </button>
                ) : (
                  <div>
                    <div className="divide-y divide-slate-100">
                      {lines.map((line, index) => (
                        <div key={line.lineId} className="px-5 pb-4 pt-3 md:px-6">
                          <div className="mb-1.5 flex items-center justify-between gap-3">
                            <span className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">Line {index + 1}</span>
                            <div className="flex items-center gap-1">
                              <span className="mr-2 text-xs text-slate-500" title="Quantity × unit price, before promotions">
                                {lineSubtotals.get(line.lineId) != null
                                  ? <>Subtotal <span className="font-semibold tabular-nums text-slate-700">{formatMoney(lineSubtotals.get(line.lineId)!, currencyCode)}</span></>
                                  : <span className="text-slate-400">Subtotal —</span>}
                              </span>
                              <button type="button" onClick={() => duplicateLine(line.lineId)} aria-label={`Duplicate line ${index + 1}`} title="Duplicate line" className="grid size-8 place-items-center rounded-lg text-slate-400 hover:bg-blue-50 hover:text-blue-700"><CopyPlus size={15} /></button>
                              <button type="button" onClick={() => setLines((current) => current.filter((item) => item.lineId !== line.lineId))} aria-label={`Remove line ${index + 1}`} title="Remove line" className="grid size-8 place-items-center rounded-lg text-slate-400 hover:bg-rose-50 hover:text-rose-600"><Trash2 size={15} /></button>
                            </div>
                          </div>
                          <div className="grid gap-3 md:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)_118px_minmax(128px,.9fr)] md:items-start">
                            <label className="field-label">Product ID<input id={`product-${line.lineId}`} value={line.productId} onChange={(event) => updateLine(line.lineId, 'productId', event.target.value)} placeholder="Product identifier" className="field-input mt-1.5 h-10 w-full" /></label>
                            <label className="field-label">Category ID<span className="sr-only"> (optional)</span><input value={line.categoryId} onChange={(event) => updateLine(line.lineId, 'categoryId', event.target.value)} placeholder="Optional" className="field-input mt-1.5 h-10 w-full" /></label>
                            <QuantityStepper lineId={line.lineId} lineNumber={index + 1} value={line.quantity} onChange={(value) => updateLine(line.lineId, 'quantity', value)} onStep={(delta) => stepQuantity(line.lineId, delta)} />
                            <PriceInput lineId={line.lineId} value={line.unitPrice} currency={currencyCode} onChange={(value) => updateLine(line.lineId, 'unitPrice', value)} />
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}

                {lines.length > 0 && (
                  <div className="flex items-baseline justify-between gap-3 border-t border-slate-100 px-5 py-3 text-sm sm:px-6">
                    <span className="text-slate-500">Subtotal before promotions</span>
                    {cartSubtotal !== null
                      ? <span className="font-semibold tabular-nums text-slate-900">{formatMoney(cartSubtotal, currencyCode)}</span>
                      : <span className="text-xs text-slate-400">Complete every quantity and price</span>}
                  </div>
                )}

                <div className="flex flex-col justify-between gap-3 border-t border-slate-100 bg-slate-50/50 px-5 py-4 sm:flex-row sm:items-center sm:px-6">
                  <p className="m-0 flex items-center gap-2 text-xs leading-5 text-slate-500"><ShieldCheck size={15} className="shrink-0 text-slate-400" />Promotion compatibility and totals are calculated by the API.</p>
                  <button type="submit" disabled={busy !== null} className="button-primary h-11 w-full sm:w-auto sm:min-w-[160px]">{busy === 'create' ? 'Calculating quote…' : <>{stale ? 'Recalculate quote' : 'Calculate quote'} <ChevronRight size={16} /></>}</button>
                </div>
              </section>
            </form>

            <div className="space-y-5">
            <section aria-label="Quote result" aria-busy={busy !== null} className="surface-card min-h-[440px] overflow-hidden">
              {quote ? (
                <div>
                  {stale && (
                    <div role="status" className="flex items-start gap-2 border-b border-amber-200 bg-amber-50 px-5 py-3 text-xs font-medium text-amber-900 sm:px-6">
                      <AlertTriangle size={15} className="mt-px shrink-0 text-amber-600" /><span>Cart changed since this quote was calculated.</span>
                    </div>
                  )}
                  {readOnly && (
                    <div role="status" className="flex items-start gap-2 border-b border-slate-200 bg-slate-50 px-5 py-3 text-xs font-medium text-slate-700 sm:px-6">
                      <History size={15} className="mt-px shrink-0 text-slate-500" /><span>Read-only historical quote. Its cart could not be loaded into the form.</span>
                    </div>
                  )}
                  <div className="border-b border-slate-100 px-5 py-5 sm:px-6">
                    <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
                      <div className="flex items-center gap-2 text-sm font-semibold text-slate-800"><span className="grid size-8 place-items-center rounded-lg bg-emerald-50 text-emerald-700"><Check size={16} /></span>Quote ready</div>
                      <div className="flex items-center gap-2">
                        <ExpiryBadge expiresAt={quote.expiresAt} />
                        <span className="rounded-full bg-slate-100 px-2.5 py-1 text-[11px] font-medium text-slate-600">{quote.result.currencyCode}</span>
                      </div>
                    </div>
                    <p className="mb-1 text-[11px] font-medium uppercase tracking-wider text-slate-400">Quote ID</p>
                    <div className="flex items-start gap-2">
                      <span className="min-w-0 break-all font-mono text-xs text-slate-700">{quote.id}</span>
                      <button type="button" onClick={() => void copyQuoteId(quote.id)} aria-label="Copy quote ID" title="Copy quote ID" className="grid size-7 shrink-0 place-items-center rounded-md border border-slate-200 text-slate-500 hover:border-blue-200 hover:text-blue-700"><Copy size={13} /></button>
                    </div>
                    <div className="mt-4 grid gap-2 rounded-lg bg-slate-50 px-3.5 py-3 text-xs sm:grid-cols-2">
                      <div className="min-w-0 break-all"><span className="text-slate-400">Rule set </span><span className="font-mono text-slate-700">{quote.ruleSetVersionId}</span></div>
                      <div><span className="text-slate-400">Evaluator </span><span className="font-medium text-slate-700">{quote.evaluatorVersion}</span></div>
                    </div>
                  </div>

                  <div className={`space-y-3 px-5 py-5 transition-opacity sm:px-6 ${stale ? 'opacity-50' : ''}`}>
                    <MoneyRow label="Original total" value={quote.result.originalTotalMinor} currency={quote.currencyCode} />
                    <MoneyRow label="Total discount" value={quote.result.discountMinor} currency={quote.currencyCode} tone="green" />
                    {quote.result.orderLevelDiscountMinor > 0 && <MoneyRow label="Includes order-level discount" value={quote.result.orderLevelDiscountMinor} currency={quote.currencyCode} subtle />}
                    <div className="my-4 border-t border-dashed border-slate-200" />
                    <div className="flex items-end justify-between gap-3"><span className="text-sm font-semibold text-slate-700">Final total</span><span className="text-[25px] font-semibold tracking-tight text-slate-900">{formatMoney(quote.result.finalTotalMinor, quote.currencyCode)}</span></div>
                  </div>

                  <div className="border-t border-slate-100 px-5 py-5 sm:px-6">
                    <div className="mb-3 flex items-center justify-between"><h3 className="m-0 text-sm font-semibold text-slate-800">Promotion decisions</h3><span className="text-xs text-slate-400">{quote.result.selectedPromotions?.length ?? 0} applied</span></div>
                    {quote.result.selectedPromotions?.length ? <div className="space-y-2">
                      {quote.result.selectedPromotions.map((promotion) => <AppliedPromotion key={promotion.promotionId} quote={quote} promotion={promotion} />)}
                    </div> : <p className="mb-0 rounded-lg bg-slate-50 px-3 py-3 text-xs leading-5 text-slate-500">No promotion was selected for this cart.</p>}
                    <DecisionDetails quote={quote} />
                  </div>

                  <div className="flex items-center gap-2 border-t border-slate-100 px-5 py-3 text-[11px] text-slate-400 sm:px-6"><Clock3 size={14} className="shrink-0" />Created {new Date(quote.createdAt).toLocaleString()} · expires {new Date(quote.expiresAt).toLocaleString()}</div>
                </div>
              ) : busy ? (
                <ResultSkeleton label={busy === 'create' ? 'Calculating quote…' : 'Loading quote…'} />
              ) : (
                <div className="flex min-h-[440px] flex-col items-center justify-center px-8 py-12 text-center">
                  <span className="mb-4 grid size-14 place-items-center rounded-2xl border border-blue-100 bg-blue-50 text-blue-700"><ReceiptText size={24} strokeWidth={1.7} /></span>
                  <h2 className="mb-2 text-base font-semibold text-slate-800">Your quote will appear here</h2>
                  <p className="mb-0 max-w-[260px] text-sm leading-6 text-slate-500">Add cart items and calculate a quote to see the backend’s pricing result and rule explanations.</p>
                  <div className="mt-6 flex items-center gap-2 rounded-full border border-slate-200 px-3 py-1.5 text-[11px] text-slate-500"><ArrowDownToLine size={13} />No local price estimates</div>
                </div>
              )}
            </section>
            <RecentQuotes idPrefix="recent-quotes" className="hidden lg:block" entries={recentQuotes.entries} activeId={quote?.id ?? null} disabled={busy !== null} onOpen={openRecentQuote} onClear={recentQuotes.clear} />
            </div>
          </div>

          {quote && <LineBreakdown quote={quote} dimmed={stale} />}

          <footer className="mt-7 flex flex-col justify-between gap-2 border-t border-slate-200 pt-4 text-xs text-slate-400 sm:flex-row"><span>Prism · Promotion and Pricing Engine</span><span>Prices are submitted to the API in integer minor currency units.</span></footer>
        </div>
      </main>

      <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-5 z-30 flex justify-center px-4">
        {toast && <div className="rounded-lg bg-slate-900 px-3.5 py-2 text-xs font-medium text-white shadow-lg">{toast}</div>}
      </div>
    </div>
  )
}

/* ---------- Readable results (Phase 2.1–2.3) ---------- */

function shortId(id: string) {
  return id.slice(0, 8)
}

/** "Line 2 · product-17" from the quote's own input; falls back to a short line ID. */
function lineLabel(quote: QuoteResponse, lineId: string) {
  const items = Array.isArray(quote.input?.items) ? quote.input.items : []
  const index = items.findIndex((item) => item?.lineId === lineId)
  if (index < 0) return shortId(lineId)
  return items[index].productId ? `Line ${index + 1} · ${items[index].productId}` : `Line ${index + 1}`
}

function AppliedPromotion({ quote, promotion }: { quote: QuoteResponse; promotion: PromotionApplication }) {
  const currency = quote.currencyCode
  const allocations = Object.entries(promotion.lineDiscountAllocationsMinor ?? {})
  return (
    <details className="group rounded-lg border border-emerald-100 bg-emerald-50/50">
      <summary className="flex cursor-pointer list-none items-start justify-between gap-3 px-3 py-2.5">
        <div className="flex min-w-0 items-start gap-2">
          <Check size={15} className="mt-0.5 shrink-0 text-emerald-700" />
          <div className="min-w-0">
            <p className="mb-0 truncate font-mono text-[11px] text-slate-700" title={promotion.promotionId}>{shortId(promotion.promotionId)}</p>
            <p className="mb-0 mt-1 text-[11px] text-slate-500">
              {promotion.affectedLineIds.length ? `Affects ${promotion.affectedLineIds.map((id) => lineLabel(quote, id)).join(', ')}` : 'Order-level application'}
            </p>
          </div>
        </div>
        <div className="shrink-0 text-right">
          <p className="m-0 text-xs font-semibold text-emerald-700">−{formatMoney(promotion.totalDiscountMinor, currency)}</p>
          {promotion.orderLevelDiscountMinor > 0 && <p className="mb-0 mt-0.5 text-[10px] text-slate-500">incl. {formatMoney(promotion.orderLevelDiscountMinor, currency)} order-level</p>}
          {allocations.length > 0 && <ChevronDown size={13} aria-hidden="true" className="ml-auto mt-1 text-slate-400 transition-transform group-open:rotate-180" />}
        </div>
      </summary>
      {allocations.length > 0 && (
        <ul className="m-0 list-none space-y-1 border-t border-emerald-100 px-3 py-2 pl-9 text-[11px] text-slate-600">
          {allocations.map(([lineId, amount]) => (
            <li key={lineId} className="flex justify-between gap-3"><span>{lineLabel(quote, lineId)}</span><span className="font-medium text-emerald-700">−{formatMoney(amount, currency)}</span></li>
          ))}
        </ul>
      )}
    </details>
  )
}

/**
 * Per-line breakdown. Line total is plain qty × unit price (BigInt); discounts and the final
 * total come from the server's allocations — the UI never computes a discount itself.
 */
function LineBreakdown({ quote, dimmed }: { quote: QuoteResponse; dimmed: boolean }) {
  const items = Array.isArray(quote.input?.items) ? quote.input.items : []
  if (items.length === 0) return null
  const currency = quote.currencyCode
  const allocations = quote.result.lineDiscountAllocationsMinor ?? {}
  const rows = items.map((item, index) => {
    const lineTotal = BigInt(item.quantity) * BigInt(item.unitPriceMinor)
    const discount = BigInt(allocations[item.lineId] ?? 0)
    return { item, index, lineTotal, discount, net: lineTotal - discount }
  })
  const lineDiscounts = rows.reduce((sum, row) => sum + row.discount, 0n)
  const money = (value: number | bigint) => formatMoney(value, currency)

  return (
    <section aria-labelledby="breakdown-heading" className={`surface-card mt-5 overflow-hidden transition-opacity ${dimmed ? 'opacity-50' : ''}`}>
      <div className="border-b border-slate-100 px-5 py-4 sm:px-6"><h2 id="breakdown-heading" className="m-0 text-base font-semibold">Line breakdown</h2></div>

      <table className="hidden w-full border-collapse text-sm md:table">
        <thead>
          <tr className="bg-slate-50/70 text-left text-[10px] font-semibold uppercase tracking-wider text-slate-400">
            <th scope="col" className="px-6 py-2.5 font-semibold">Line</th>
            <th scope="col" className="px-3 py-2.5 font-semibold">Product</th>
            <th scope="col" className="px-3 py-2.5 text-right font-semibold">Qty</th>
            <th scope="col" className="px-3 py-2.5 text-right font-semibold">Unit price</th>
            <th scope="col" className="px-3 py-2.5 text-right font-semibold">Line total</th>
            <th scope="col" className="px-3 py-2.5 text-right font-semibold">Discount</th>
            <th scope="col" className="px-6 py-2.5 text-right font-semibold">Net</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100 text-slate-700">
          {rows.map(({ item, index, lineTotal, discount, net }) => (
            <tr key={item.lineId}>
              <th scope="row" className="px-6 py-3 text-left font-medium text-slate-800">Line {index + 1}</th>
              <td className="px-3 py-3">{item.productId}{item.categoryId && <span className="ml-1.5 text-xs text-slate-400">{item.categoryId}</span>}</td>
              <td className="px-3 py-3 text-right tabular-nums">{item.quantity}</td>
              <td className="px-3 py-3 text-right tabular-nums">{money(item.unitPriceMinor)}</td>
              <td className="px-3 py-3 text-right tabular-nums">{money(lineTotal)}</td>
              <td className="px-3 py-3 text-right tabular-nums text-emerald-700">{discount > 0n ? `−${money(discount)}` : '—'}</td>
              <td className="px-6 py-3 text-right font-medium tabular-nums">{money(net)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot className="border-t border-slate-200 text-slate-600">
          <BreakdownTotal label="Subtotal" value={money(quote.result.originalTotalMinor)} />
          <BreakdownTotal label="Line discounts" value={lineDiscounts > 0n ? `−${money(lineDiscounts)}` : money(0)} tone="green" />
          {quote.result.orderLevelDiscountMinor > 0 && <BreakdownTotal label="Order-level discount" value={`−${money(quote.result.orderLevelDiscountMinor)}`} tone="green" />}
          <BreakdownTotal label="Final total" value={money(quote.result.finalTotalMinor)} strong />
        </tfoot>
      </table>

      <ul className="m-0 list-none divide-y divide-slate-100 p-0 md:hidden">
        {rows.map(({ item, index, lineTotal, discount, net }) => (
          <li key={item.lineId} className="px-5 py-4 text-sm">
            <p className="mb-2 font-medium text-slate-800">Line {index + 1} · {item.productId}</p>
            <dl className="m-0 grid grid-cols-2 gap-x-4 gap-y-1 text-xs">
              <dt className="text-slate-500">Qty × unit price</dt><dd className="m-0 text-right tabular-nums">{item.quantity} × {money(item.unitPriceMinor)}</dd>
              <dt className="text-slate-500">Line total</dt><dd className="m-0 text-right tabular-nums">{money(lineTotal)}</dd>
              <dt className="text-slate-500">Discount</dt><dd className="m-0 text-right tabular-nums text-emerald-700">{discount > 0n ? `−${money(discount)}` : '—'}</dd>
              <dt className="font-medium text-slate-700">Net</dt><dd className="m-0 text-right font-medium tabular-nums">{money(net)}</dd>
            </dl>
          </li>
        ))}
        <li className="space-y-1 bg-slate-50/60 px-5 py-4 text-xs">
          <p className="m-0 flex justify-between"><span className="text-slate-500">Subtotal</span><span>{money(quote.result.originalTotalMinor)}</span></p>
          <p className="m-0 flex justify-between"><span className="text-slate-500">Line discounts</span><span className="text-emerald-700">{lineDiscounts > 0n ? `−${money(lineDiscounts)}` : money(0)}</span></p>
          {quote.result.orderLevelDiscountMinor > 0 && <p className="m-0 flex justify-between"><span className="text-slate-500">Order-level discount</span><span className="text-emerald-700">−{money(quote.result.orderLevelDiscountMinor)}</span></p>}
          <p className="m-0 flex justify-between pt-1 text-sm font-semibold text-slate-900"><span>Final total</span><span>{money(quote.result.finalTotalMinor)}</span></p>
        </li>
      </ul>
    </section>
  )
}

function BreakdownTotal({ label, value, tone, strong }: { label: string; value: string; tone?: 'green'; strong?: boolean }) {
  return (
    <tr>
      <th scope="row" colSpan={6} className={`px-6 py-2 text-right ${strong ? 'text-sm font-semibold text-slate-900' : 'text-xs font-medium'}`}>{label}</th>
      <td className={`px-6 py-2 text-right tabular-nums ${strong ? 'text-base font-semibold text-slate-900' : 'text-xs'} ${tone === 'green' ? 'text-emerald-700' : ''}`}>{value}</td>
    </tr>
  )
}

/* ---------- Cart subtotals (Phase 3.2) ---------- */

/** qty × unit price in minor units (BigInt), or null while the quantity or price is not valid yet. */
function lineSubtotal(line: CartLine, currency: string): bigint | null {
  const quantity = line.quantity.trim()
  if (!/^\d+$/.test(quantity) || BigInt(quantity) < 1n || BigInt(quantity) > MAX_QUANTITY) return null
  const price = majorToMinor(line.unitPrice, currency)
  return price.ok ? BigInt(quantity) * price.minor : null
}

/* ---------- Quantity stepper (Phase 3.4) ---------- */

type QuantityStepperProps = {
  lineId: string
  lineNumber: number
  value: string
  onChange: (value: string) => void
  onStep: (delta: 1n | -1n) => void
}

function QuantityStepper({ lineId, lineNumber, value, onChange, onStep }: QuantityStepperProps) {
  const inputId = `quantity-${lineId}`
  const trimmed = value.trim()
  const valid = /^\d+$/.test(trimmed)
  const amount = valid ? BigInt(trimmed) : null
  const stepButton = 'grid w-9 shrink-0 place-items-center border border-[#dbe2ea] bg-white text-slate-500 hover:bg-slate-50 hover:text-blue-700 disabled:cursor-not-allowed! disabled:opacity-40!'
  return (
    <div>
      <label htmlFor={inputId} className="field-label">Quantity</label>
      <div className="mt-1.5 flex h-10">
        <button type="button" onClick={() => onStep(-1n)} disabled={amount !== null && amount <= 1n} aria-label={`Decrease quantity of line ${lineNumber}`} className={`${stepButton} rounded-l-[9px] border-r-0`}><Minus size={14} /></button>
        <input
          id={inputId}
          inputMode="numeric"
          value={value}
          onChange={(event) => onChange(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
              event.preventDefault()
              onStep(event.key === 'ArrowUp' ? 1n : -1n)
            }
          }}
          className="field-input h-10 w-full min-w-0 rounded-none! px-1! text-center tabular-nums"
        />
        <button type="button" onClick={() => onStep(1n)} disabled={amount !== null && amount >= MAX_QUANTITY} aria-label={`Increase quantity of line ${lineNumber}`} className={`${stepButton} rounded-r-[9px] border-l-0`}><Plus size={14} /></button>
      </div>
    </div>
  )
}

/* ---------- Major-unit price input (Phase 3.1) ---------- */

function PriceInput({ lineId, value, currency, onChange }: { lineId: string; value: string; currency: string; onChange: (value: string) => void }) {
  const parsed = value.trim() ? majorToMinor(value, currency) : null
  const messageId = `price-${lineId}-message`
  const digits = currencyDigits(currency)
  return (
    <label className="field-label">
      Unit price
      <span className="relative mt-1.5 block">
        <span aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-[13px] font-normal text-slate-400">{currencySymbol(currency)}</span>
        <input
          inputMode={digits === 0 ? 'numeric' : 'decimal'}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          placeholder={digits === 0 ? '0' : `0.${'0'.repeat(digits)}`}
          aria-invalid={parsed !== null && !parsed.ok}
          aria-describedby={parsed ? messageId : undefined}
          className={`field-input h-10 w-full pl-8! ${parsed && !parsed.ok ? 'border-rose-400!' : ''}`}
        />
      </span>
      {parsed && (
        <span id={messageId} className={`mt-1 block text-[11px] font-normal ${parsed.ok ? 'text-slate-400' : 'text-rose-600'}`}>
          {parsed.ok ? `= ${parsed.minor.toString()} minor units` : parsed.error}
        </span>
      )}
    </label>
  )
}

const healthStyles = {
  checking: { pill: 'border-slate-200 bg-slate-50 text-slate-600', dot: 'bg-slate-400', label: 'Checking API…' },
  online: { pill: 'border-emerald-200 bg-emerald-50 text-emerald-700', dot: 'bg-emerald-500', label: 'API online' },
  offline: { pill: 'border-rose-200 bg-rose-50 text-rose-700', dot: 'bg-rose-500', label: 'API unreachable' },
} as const

function HealthPill({ status, lastChecked }: { status: HealthStatus; lastChecked: Date | null }) {
  const style = healthStyles[status]
  return (
    <div role="status" aria-live="polite" title={lastChecked ? `Last checked ${lastChecked.toLocaleTimeString()}` : 'Checking the Prism API…'} className={`flex items-center gap-2 rounded-full border px-3 py-1.5 text-xs font-medium ${style.pill}`}>
      <span aria-hidden="true" className={`size-1.5 rounded-full ${style.dot}`} />{style.label}
    </div>
  )
}

/** Display-only countdown; it never blocks any action. */
function ExpiryBadge({ expiresAt }: { expiresAt: string }) {
  const now = useNow()
  const expiry = Date.parse(expiresAt)
  if (Number.isNaN(expiry)) return null
  const remaining = expiry - now
  const totalSeconds = Math.ceil(remaining / 1000)
  const countdown = `${String(Math.floor(totalSeconds / 60)).padStart(2, '0')}:${String(totalSeconds % 60).padStart(2, '0')}`
  const tone = remaining <= 0 ? 'border-rose-200 bg-rose-50 text-rose-700'
    : remaining < EXPIRY_WARNING_MS ? 'border-amber-200 bg-amber-50 text-amber-800'
      : 'border-emerald-200 bg-emerald-50 text-emerald-700'
  return (
    <span role="timer" title={`Expires ${new Date(expiry).toLocaleString()}`} className={`rounded-full border px-2.5 py-1 text-[11px] font-medium tabular-nums ${tone}`}>
      {remaining <= 0 ? 'Expired' : `Valid · ${countdown} left`}
    </span>
  )
}

/** The prism glyph used for the logo and the favicon (public/favicon.svg). */
function PrismMark({ className = '' }: { className?: string }) {
  return (
    <svg viewBox="0 0 32 32" aria-hidden="true" className={`shrink-0 ${className}`}>
      <rect width="32" height="32" rx="8" fill="#2563eb" />
      <path d="M16 6 26 24H6Z" fill="none" stroke="#fff" strokeWidth="2.4" strokeLinejoin="round" />
      <path d="M16 6v18" stroke="#fff" strokeWidth="1.6" strokeOpacity=".7" />
    </svg>
  )
}

type RecentQuotesProps = {
  idPrefix: string
  className: string
  entries: RecentQuote[]
  activeId: string | null
  disabled: boolean
  onOpen: (id: string) => void
  onClear: () => void
}

/** Quotes remembered in this browser only (localStorage); opening one re-fetches it from the API. */
function RecentQuotes({ idPrefix, className, entries, activeId, disabled, onOpen, onClear }: RecentQuotesProps) {
  const now = useNow(30_000)
  const headingId = `${idPrefix}-heading`

  return (
    <section id={idPrefix} aria-labelledby={headingId} className={`surface-card scroll-mt-24 overflow-hidden ${className}`}>
      <div className="flex items-center justify-between gap-3 border-b border-slate-100 px-5 py-4 sm:px-6">
        <h2 id={headingId} className="m-0 flex items-center gap-2 text-sm font-semibold text-slate-800">
          <History size={16} className="text-slate-400" />Recent quotes
          {entries.length > 0 && <span className="text-xs font-normal text-slate-400">({entries.length})</span>}
        </h2>
        {entries.length > 0 && (
          <button type="button" onClick={onClear} className="button-secondary h-8 px-2.5">Clear</button>
        )}
      </div>
      {entries.length === 0 ? (
        <p className="m-0 px-5 py-5 text-xs leading-5 text-slate-500 sm:px-6">Quotes you calculate or retrieve appear here. They are remembered in this browser only.</p>
      ) : (
        <ul className="m-0 max-h-[360px] list-none divide-y divide-slate-100 overflow-y-auto p-0">
          {entries.map((entry) => {
            const expired = Date.parse(entry.expiresAt) <= now
            const active = entry.id === activeId
            return (
              <li key={entry.id}>
                <button
                  type="button"
                  disabled={disabled}
                  onClick={() => onOpen(entry.id)}
                  aria-current={active ? 'true' : undefined}
                  aria-label={`Open quote ${shortId(entry.id)}, ${formatMoney(entry.finalTotalMinor, entry.currencyCode)}, ${relativeTime(entry.createdAt, now)}${expired ? ', expired' : ''}`}
                  className={`flex w-full items-center justify-between gap-3 px-5 py-3 text-left hover:bg-slate-50 sm:px-6 ${active ? 'bg-blue-50/60' : ''}`}
                >
                  <span className="min-w-0">
                    <span className="block truncate text-xs font-medium text-slate-700">{entry.customerId || 'No customer'}</span>
                    <span className="mt-0.5 block font-mono text-[11px] text-slate-400" title={entry.id}>{shortId(entry.id)}</span>
                  </span>
                  <span className="shrink-0 text-right">
                    <span className="block text-sm font-semibold text-slate-900">{formatMoney(entry.finalTotalMinor, entry.currencyCode)}</span>
                    <span className="mt-0.5 flex items-center justify-end gap-1.5 text-[11px] text-slate-400" title={new Date(entry.createdAt).toLocaleString()}>
                      {relativeTime(entry.createdAt, now)}
                      {expired && <span className="rounded-full border border-rose-200 bg-rose-50 px-1.5 text-[10px] font-medium text-rose-700">Expired</span>}
                    </span>
                  </span>
                </button>
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}

/** Placeholder with the result panel's shape, shown while a quote is created or retrieved. */
function ResultSkeleton({ label }: { label: string }) {
  const bar = 'rounded bg-slate-200/80 motion-safe:animate-pulse'
  return (
    <div>
      <span role="status" className="sr-only">{label}</span>
      <div aria-hidden="true">
        <div className="border-b border-slate-100 px-5 py-5 sm:px-6">
          <div className="mb-4 flex items-center justify-between gap-3">
            <div className="flex items-center gap-2"><span className={`size-8 rounded-lg ${bar}`} /><span className={`h-4 w-24 ${bar}`} /></div>
            <span className={`h-6 w-32 rounded-full ${bar}`} />
          </div>
          <span className={`mb-2 block h-3 w-16 ${bar}`} />
          <span className={`block h-3.5 w-64 max-w-full ${bar}`} />
          <span className={`mt-4 block h-14 w-full rounded-lg ${bar}`} />
        </div>
        <div className="space-y-4 px-5 py-5 sm:px-6">
          {['w-24', 'w-28', 'w-20'].map((width) => (
            <div key={width} className="flex items-center justify-between gap-3"><span className={`h-3.5 ${width} ${bar}`} /><span className={`h-3.5 w-16 ${bar}`} /></div>
          ))}
          <div className="my-4 border-t border-dashed border-slate-200" />
          <div className="flex items-end justify-between gap-3"><span className={`h-4 w-20 ${bar}`} /><span className={`h-7 w-32 ${bar}`} /></div>
        </div>
        <div className="space-y-2 border-t border-slate-100 px-5 py-5 sm:px-6">
          <span className={`mb-3 block h-4 w-36 ${bar}`} />
          <span className={`block h-12 w-full rounded-lg ${bar}`} />
          <span className={`block h-12 w-full rounded-lg ${bar}`} />
        </div>
      </div>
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
