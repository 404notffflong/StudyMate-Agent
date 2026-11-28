import json
import unittest
from datetime import date, timedelta
from unittest.mock import patch

from app.main import normalize_plan_tasks, stream_plan, validate_node


class PlanWorkflowTests(unittest.TestCase):
    def test_task_minutes_with_unit(self):
        task = {"taskDate": "2026-12-01", "title": "复习", "estimatedMinutes": "45分钟"}
        self.assertEqual(normalize_plan_tasks({"tasks": [task]})[0]["estimatedMinutes"], 45)

    def test_non_object_task_reports_position(self):
        with self.assertRaisesRegex(ValueError, "第 1 项"):
            normalize_plan_tasks({"tasks": ["无效任务"]})

    def test_stream_records_review_and_capacity_changes(self):
        today = date.today()
        goal = {"startDate": str(today), "deadline": str(today + timedelta(days=1)), "dailyMinutes": 30}
        tasks = [{"title": title, "taskDate": str(today), "estimatedMinutes": 30}
                 for title in ["阅读", "练习", "总结"]]
        candidate = {"summary": "初稿", "tasks": tasks}
        review = {"summary": "已复核", "tasks": [dict(tasks[0], title="精读"), *tasks[1:]]}
        with patch("app.main.deepseek_text", side_effect=[json.dumps(candidate), json.dumps(review)]):
            events = list(stream_plan(goal, [], "generate", {"apiKey": "test"}))
        payloads = [json.loads(event.split("data: ", 1)[1]) for event in events]
        self.assertEqual([p["step"] for p in payloads[:-1]], ["start", "profile", "planner", "reviewer", "validator"])
        result = payloads[-1]
        self.assertEqual(len(result["tasks"]), 2)
        self.assertIn("精读", result["trace"][2])
        self.assertIn("顺延 1 项", result["trace"][3])
        self.assertIn("舍弃 1 项", result["trace"][3])

    def test_adjustment_starts_today_unless_deferred_or_occupied(self):
        today = date.today()
        later = str(today + timedelta(days=3))
        task = {"title": "六级听力", "taskDate": later, "estimatedMinutes": 30}
        for deferred, occupied, expected in [(False, False, str(today)), (True, False, later), (False, True, later)]:
            with self.subTest(deferred=deferred, occupied=occupied):
                state = {"mode": "adjust", "goal": {"startDate": str(today), "deadline": later},
                         "candidate": {"tasks": [task], "deferToday": deferred},
                         "tasks": [{"taskDate": str(today), "status": "IN_PROGRESS"}] if occupied else []}
                self.assertEqual(validate_node(state)["candidate"]["tasks"][0]["taskDate"], expected)

    def test_other_plans_reserve_both_time_and_task_slots(self):
        today = date.today()
        tomorrow = today + timedelta(days=1)
        later = tomorrow + timedelta(days=1)
        state = {"mode": "adjust", "goal": {"startDate": str(today), "deadline": str(later),
                 "dailyMinutes": 60, "capacity": {"minutesLimit": 90, "taskLimit": 3, "days": {
                     str(today): {"minutes": 70, "count": 1}, str(tomorrow): {"count": 3, "minutes": 45}}}},
                 "candidate": {"tasks": [{"taskDate": str(today), "title": "精听", "estimatedMinutes": 30}]}}
        self.assertEqual(validate_node(state)["candidate"]["tasks"][0]["taskDate"], str(later))
