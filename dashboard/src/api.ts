import { useEffect, useState } from 'react'

export type Rule = 'VELOCITY' | 'IMPOSSIBLE_TRAVEL' | 'UNUSUAL_AMOUNT'

export interface Transaction {
  transactionId: string
  cardId: string
  amount: number
  currency: string
  city: string
  channel: 'POS' | 'ONLINE'
  occurredAt: string
  rules: string | null
}

export interface Alert {
  transactionId: string
  rule: Rule
  detail: string
  createdAt: string
  cardId: string
  amount: number
  currency: string
  city: string
}

export interface Stats {
  transactionsLastMinute: number
  alertsLastHour: number
  p95LatencyMs: number | null
}

export interface DailyReport {
  reportDate: string
  transactionCount: number
  alertedTransactions: number
  correctAlerts: number
  fraudScenarios: number
  detectedScenarios: number
  precisionPct: number | null
  recallPct: number | null
}

/** Fetches again `everyMs` after the previous answer. Keeps the last data when a request fails. */
export function usePolling<T>(url: string, everyMs: number) {
  const [data, setData] = useState<T>()
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    let timer: number | undefined

    async function load() {
      try {
        const response = await fetch(url, { signal: controller.signal })
        if (!response.ok) throw new Error(`HTTP ${response.status}`)
        setData(await response.json())
        setFailed(false)
      } catch {
        if (controller.signal.aborted) return
        setFailed(true)
      }
      if (!controller.signal.aborted) timer = window.setTimeout(load, everyMs)
    }

    load()
    return () => {
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [url, everyMs])

  return { data, failed }
}
