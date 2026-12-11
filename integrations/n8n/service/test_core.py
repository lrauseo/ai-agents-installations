import unittest
from core import hashed_vector, compact_logs, evidence_key, redact
class CoreTests(unittest.TestCase):
    def test_vector(self):
        v=hashed_vector("Keycloak auth gateway")
        self.assertEqual(len(v),384)
        self.assertAlmostEqual(sum(x*x for x in v),1)
        self.assertEqual(v,hashed_vector("Keycloak auth gateway"))
    def test_logs(self):
        r=compact_logs("INFO ok\nERROR token=secret123\nERROR token=secret123")
        self.assertEqual(r["matching_lines"],2)
        self.assertEqual(r["groups"][0]["count"],2)
        self.assertNotIn("secret123",str(r))
    def test_fingerprint(self):
        self.assertNotEqual(evidence_key("mvn test","jdk17","a"),evidence_key("mvn test","jdk21","a"))
    def test_redact(self):
        self.assertNotIn("abc@example.com",redact("abc@example.com"))
if __name__=="__main__": unittest.main()
