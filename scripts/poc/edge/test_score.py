"""仅用虚构行检查分母、缺失和失败处理。"""
import unittest
from score import evaluate


class ScoreTest(unittest.TestCase):
    def test_no_measurement(self):
        result = evaluate([])
        self.assertIsNone(result["hit5"])
        self.assertIsNone(result["fidelity"])

    def test_denominators(self):
        rows = [dict(id=str(i), truth=t, result=r, hit5="", facts="", supported="")
                for i, (t, r) in enumerate([("yes","ask"), ("yes","correct"), ("no","ask"),
                                            ("no","fail"), ("no","wrong"), ("","")])]
        rows[1].update(hit5="1", facts="3", supported="2",citations="2",valid_citations="1")
        result = evaluate(rows)
        self.assertEqual(0.5,result["answer_accuracy"])
        self.assertEqual(0.5,result["citation_precision"])
        self.assertEqual(1, result["hit5"])
        self.assertEqual(0.5, result["false_refusal"])
        self.assertEqual(0.3333, result["correct_refusal"])
        self.assertEqual(0.3333, result["false_yes"])
        self.assertEqual(0.6667, result["fidelity"])
        self.assertEqual(1, result["counts"]["pending"])

    def test_invalid_data(self):
        row = dict(id="1", truth="yes", result="wrong", hit5="0", facts="1", supported="2")
        with self.assertRaises(ValueError):
            evaluate([row])
        row["supported"] = "1"
        with self.assertRaises(ValueError):
            evaluate([row, row])
