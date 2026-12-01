import unittest
from jarvis_pc_mcp_agent import Agent


class AgentPolicyTests(unittest.TestCase):
    def test_only_fixed_tools_are_advertised(self):
        names = {tool["name"] for tool in Agent.tools()}
        self.assertEqual(names, {
            "pc.get_status", "pc.list_processes", "pc.open_url",
            "pc.open_app", "pc.lock_screen"
        })

    def test_unknown_tool_fails_closed(self):
        result = Agent({"apps": {}}).call("pc.run_shell", {"command": "whoami"})
        self.assertTrue(result["isError"])

    def test_open_url_rejects_non_http_scheme(self):
        result = Agent({"apps": {}}).call("pc.open_url", {"url": "file:///etc/passwd"})
        self.assertTrue(result["isError"])

    def test_open_app_requires_exact_admin_allow_list(self):
        result = Agent({"apps": {}}).call("pc.open_app", {"app": "unlisted"})
        self.assertTrue(result["isError"])

    def test_config_rejects_shell_launcher(self):
        with self.assertRaises(ValueError):
            Agent({"apps": {"bad": ["powershell", "-Command", "whoami"]}})

    def test_read_only_annotations_are_explicit(self):
        tools = {tool["name"]: tool for tool in Agent.tools()}
        self.assertTrue(tools["pc.get_status"]["annotations"]["readOnlyHint"])
        self.assertFalse(tools["pc.open_app"]["annotations"]["readOnlyHint"])
        self.assertFalse(tools["pc.lock_screen"]["annotations"]["readOnlyHint"])


if __unit_test__ == "__main__":
    unittest.main()
