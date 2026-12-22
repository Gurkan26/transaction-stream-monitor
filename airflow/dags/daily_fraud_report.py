"""Every night: how good were yesterday's alerts, compared with the simulator's answer key?"""
from datetime import timedelta
from pathlib import Path

import pendulum
from airflow.providers.postgres.hooks.postgres import PostgresHook
from airflow.sdk import dag, get_current_context, task
from airflow.sdk.exceptions import AirflowSkipException
from airflow.timetables.interval import CronDataIntervalTimetable

ISTANBUL = pendulum.timezone("Europe/Istanbul")
SQL = (Path(__file__).parent / "daily_report.sql").read_text()


@dag(
    dag_id="daily_fraud_report",
    # At 00:15 the interval runs from the previous 00:15, so its start falls on the day to report.
    schedule=CronDataIntervalTimetable("15 0 * * *", timezone=ISTANBUL),
    start_date=pendulum.datetime(2026, 1, 1, tz=ISTANBUL),
    catchup=False,  # past days are recomputed on purpose, with a backfill
    params={"report_date": None},  # optional YYYY-MM-DD for a manual run
    default_args={"retries": 3, "retry_delay": timedelta(minutes=2)},
)
def daily_fraud_report():
    @task
    def build_report() -> str:
        context = get_current_context()
        requested = context["params"].get("report_date")
        if requested:
            day = pendulum.parse(requested).to_date_string()
        else:
            day = context["data_interval_start"].in_timezone(ISTANBUL).to_date_string()
        rows = PostgresHook("tsm").get_first(SQL, parameters={"report_date": day})
        if not rows:
            raise AirflowSkipException(f"No transactions on {day}")
        return day

    @task
    def check_report(day: str) -> None:
        """Fail loudly instead of publishing numbers that cannot be right."""
        total, alerted, correct, scenarios, detected = PostgresHook("tsm").get_first(
            """SELECT transaction_count, alerted_transactions, correct_alerts, fraud_scenarios, detected_scenarios
               FROM reporting.daily_report WHERE report_date = %s""", parameters=(day,))
        if not (correct <= alerted <= total and detected <= scenarios):
            raise ValueError(f"Inconsistent report for {day}")
        print(f"{day}: {total} transactions, {correct}/{alerted} alerts correct, {detected}/{scenarios} scenarios found")

    check_report(build_report())


daily_fraud_report()
