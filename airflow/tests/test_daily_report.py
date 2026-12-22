"""Checks the report SQL against a small day whose right answer is known. Everything is rolled back.

docker compose exec airflow python /opt/airflow/tests/test_daily_report.py
"""
import unittest
import uuid
from pathlib import Path

import psycopg2

SQL = (Path(__file__).parents[1] / "dags" / "daily_report.sql").read_text()
DAY = "2001-05-10"


class DailyReportTest(unittest.TestCase):
    def setUp(self):
        self.db = psycopg2.connect("postgresql://postgres:postgres@postgres/tsm")
        self.cur = self.db.cursor()

    def tearDown(self):
        self.db.rollback()
        self.db.close()

    def add(self, at, alerted=False, scenario=None, card="CARD-T"):
        tx = str(uuid.uuid4())
        self.cur.execute(
            """INSERT INTO fraud.card_transaction
               (transaction_id, card_id, amount, currency, city, channel, occurred_at, published_at)
               VALUES (%s, %s, 10, 'TRY', 'IZMIR', 'POS', %s, %s)""", (tx, card, at, at))
        if alerted:
            for rule in ("VELOCITY", "UNUSUAL_AMOUNT"):  # two alerts must not count a transaction twice
                self.cur.execute("INSERT INTO fraud.alert VALUES (%s, %s, '')", (tx, rule))
        if scenario:
            self.cur.execute("INSERT INTO simulation.fraud_label VALUES (%s, %s, 'CARD_TESTING', %s)",
                             (tx, scenario, at))

    def report(self):
        self.cur.execute(SQL, {"report_date": DAY})
        self.cur.execute("""SELECT transaction_count, alerted_transactions, correct_alerts, fraud_scenarios,
                            detected_scenarios, precision_pct, recall_pct
                            FROM reporting.daily_report WHERE report_date = %s""", (DAY,))
        rows = self.cur.fetchall()
        self.assertEqual(len(rows), 1)
        return tuple(None if v is None else float(v) for v in rows[0])

    def test_precision_and_recall(self):
        found, missed = str(uuid.uuid4()), str(uuid.uuid4())
        self.add(f"{DAY} 12:00+03", scenario=found)
        self.add(f"{DAY} 12:01+03", scenario=found, alerted=True)
        self.add(f"{DAY} 13:00+03", scenario=missed)
        self.add(f"{DAY} 14:00+03", alerted=True)
        self.add(f"{DAY} 15:00+03")
        self.add(f"{DAY} 15:00+03", card="LOAD-1", alerted=True)
        self.assertEqual(self.report(), (5, 2, 1, 2, 1, 50, 50))
        self.assertEqual(self.report(), (5, 2, 1, 2, 1, 50, 50))  # running it again changes nothing

    def test_no_report_for_a_day_without_data(self):
        self.cur.execute(SQL, {"report_date": DAY})
        self.assertIsNone(self.cur.fetchone())

    def test_a_day_is_a_day_in_istanbul(self):
        self.add("2001-05-09 23:59:59+03")
        self.add("2001-05-10 00:00:00+03")
        self.add("2001-05-10 23:59:59+03")
        self.add("2001-05-11 00:00:00+03")
        self.assertEqual(self.report(), (2, 0, 0, 0, 0, None, None))


if __name__ == "__main__":
    unittest.main()
