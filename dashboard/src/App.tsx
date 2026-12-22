import type { ReactNode } from 'react'
import { usePolling, type Alert, type DailyReport, type Rule, type Stats, type Transaction } from './api'

const RULE_NAMES: Record<Rule, string> = {
  VELOCITY: 'Too many payments',
  IMPOSSIBLE_TRAVEL: 'Impossible travel',
  UNUSUAL_AMOUNT: 'Unusual amount',
}

const number = new Intl.NumberFormat('en')
const time = (iso: string) => new Date(iso).toLocaleTimeString('en-GB')
const money = (amount: number, currency: string) =>
  new Intl.NumberFormat('en', { style: 'currency', currency }).format(amount)
const percent = (value: number | null) => (value === null ? '–' : `${value.toFixed(1)}%`)

export function App() {
  const stats = usePolling<Stats>('/api/stats', 2000)
  const alerts = usePolling<Alert[]>('/api/alerts?limit=30', 2000)
  const transactions = usePolling<Transaction[]>('/api/transactions?limit=30', 2000)
  const reports = usePolling<DailyReport[]>('/api/reports', 30000)
  const offline = stats.failed || alerts.failed || transactions.failed

  return (
    <main>
      <header>
        <h1>Transaction Stream Monitor</h1>
        <p role="status" className={offline ? 'status offline' : 'status'}>
          {offline ? '✕ Fraud service unreachable, showing the last known data' : '● Live'}
        </p>
      </header>

      <dl className="tiles">
        <Tile label="Transactions, last minute" value={stats.data && number.format(stats.data.transactionsLastMinute)} />
        <Tile label="Alerts, last hour" value={stats.data && number.format(stats.data.alertsLastHour)} />
        <Tile
          label="Kafka to database, p95"
          value={stats.data && (stats.data.p95LatencyMs === null ? '–' : `${Math.round(stats.data.p95LatencyMs)} ms`)}
        />
      </dl>

      <div className="columns">
        <Panel title="Alerts" head={['Time', 'Card', 'Rule', 'Amount']} empty="No alerts yet" rows={alerts.data?.map((a) => (
          <tr key={a.transactionId + a.rule}>
            <td>{time(a.createdAt)}</td>
            <td>{a.cardId}</td>
            <td><strong>⚠ {RULE_NAMES[a.rule]}</strong><small>{a.detail}</small></td>
            <td className="numeric">{money(a.amount, a.currency)}</td>
          </tr>
        ))} />
        <Panel title="Transactions" head={['Time', 'Card', 'City', 'Amount']} empty="Waiting for transactions" rows={transactions.data?.map((t) => (
          <tr key={t.transactionId} className={t.rules ? 'flagged' : undefined}>
            <td>{time(t.occurredAt)}</td>
            <td>{t.rules && <span title={t.rules} aria-label="Suspicious">⚠ </span>}{t.cardId}</td>
            <td>{t.city}<small>{t.channel}</small></td>
            <td className="numeric">{money(t.amount, t.currency)}</td>
          </tr>
        ))} />
      </div>

      <Panel
        title="Nightly report"
        note="Precision: share of alerts that were fraud. Recall: share of fraud scenarios found. Simulated data."
        head={['Day', 'Transactions', 'Alerts', 'Fraud scenarios', 'Precision', 'Recall']}
        empty="Airflow has not produced a report yet"
        rows={reports.data?.map((r) => (
          <tr key={r.reportDate}>
            <td>{r.reportDate}</td>
            <td className="numeric">{number.format(r.transactionCount)}</td>
            <td className="numeric">{number.format(r.alertedTransactions)}</td>
            <td className="numeric">{number.format(r.fraudScenarios)}</td>
            <td className="numeric">{percent(r.precisionPct)}</td>
            <td className="numeric">{percent(r.recallPct)}</td>
          </tr>
        ))}
      />
    </main>
  )
}

function Tile({ label, value }: { label: string; value: string | undefined }) {
  return (
    <div>
      <dt>{label}</dt>
      <dd>{value ?? '…'}</dd>
    </div>
  )
}

interface PanelProps {
  title: string
  note?: string
  head: string[]
  empty: string
  rows: ReactNode[] | undefined
}

/** The first column and text columns are left aligned; cells marked numeric align right. */
function Panel({ title, note, head, empty, rows }: PanelProps) {
  const numericFrom = head.length === 6 ? 1 : 3
  return (
    <section>
      <h2>{title}</h2>
      {note && <p className="note">{note}</p>}
      <div className="scroll">
        <table>
          <thead>
            <tr>{head.map((h, i) => <th key={h} className={i >= numericFrom ? 'numeric' : undefined}>{h}</th>)}</tr>
          </thead>
          <tbody>{rows?.length ? rows : <tr><td colSpan={head.length}>{rows ? empty : 'Loading…'}</td></tr>}</tbody>
        </table>
      </div>
    </section>
  )
}
