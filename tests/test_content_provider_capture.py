import importlib.util,json,unittest
from pathlib import Path
root=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("capture",root/"tools/capture_content_language.py")
c=importlib.util.module_from_spec(spec);spec.loader.exec_module(c)
class ProviderCapture(unittest.TestCase):
 def test_command_is_read_only(self):
  args=c.parser().parse_args(["--source","provider"])
  cmd=c.device_command(args,"REALDEVICE")
  self.assertNotIn("su",cmd);self.assertNotIn("settings",cmd)
  self.assertEqual(cmd[-2:],["--method","contentDiagnostics"])
 def test_framing_and_privacy(self):
  row=json.dumps({"schema":1,"session":"12345678-1234-1234-1234-123456789abc","seq":1,"event":"CONTENT_TRACE_FAILURE","detail":"stage=LYRICS title=private-title lyrics=private-lyrics resource=12345"})
  lines=c.provider_lines("Result: Bundle[{events=AM_ENHANCER_CONTENT_BEGIN\n"+row+"\nAM_ENHANCER_CONTENT_END, readOnly=true}]")
  self.assertEqual(len(lines),1)
  selected=c.selected_record(lines[0],"provider")
  self.assertEqual(selected["capture_source"],"provider")
  self.assertNotIn("private",json.dumps(selected));self.assertNotIn("12345",selected["detail"])
 def test_editorial_templates_and_storefronts_survive_provider_framing(self):
  detail="source_storefront=tr display_storefront=cn actual_storefront=unavailable path=/v1/editorial/{storefront}/rooms/{resource} language=zh-Hans-CN"
  row=json.dumps({"schema":1,"session":"12345678-1234-1234-1234-123456789abc","seq":2,"event":"CONTENT_EDITORIAL_REQUEST_PREPARED","detail":detail+" title=private-title lyrics=private-lyrics account=private-account"})
  lines=c.provider_lines("Result: Bundle[{events=AM_ENHANCER_CONTENT_BEGIN\n"+row+"\nAM_ENHANCER_CONTENT_END, readOnly=true}]")
  selected=c.selected_record(lines[0],"provider")
  self.assertEqual(selected["detail"],detail)
  self.assertNotIn("private",json.dumps(selected))

 def test_empty_history(self):
  self.assertEqual(c.provider_lines("Result: Bundle[{events=AM_ENHANCER_CONTENT_BEGIN\nAM_ENHANCER_CONTENT_END}]"),[])
 def test_invalid_and_duplicate_framing(self):
  for text in ("Result: Bundle[{}]","private credentials", "AM_ENHANCER_CONTENT_BEGIN\nAM_ENHANCER_CONTENT_ENDAM_ENHANCER_CONTENT_BEGIN\nAM_ENHANCER_CONTENT_END"):
   with self.assertRaises(c.CaptureError):c.provider_lines(text)
 def test_oversize(self):
  with self.assertRaises(c.CaptureError):c.provider_lines("AM_ENHANCER_CONTENT_BEGIN\n"+"x"*(192*1024+1)+"\nAM_ENHANCER_CONTENT_END")
 def test_zero_exit_denial(self):
  r=c.Result(0,b"Error: java.lang.SecurityException: denied",b"","",45)
  self.assertEqual(c.failure_state(r,"provider"),"PROVIDER_ACCESS_DENIED")
 def test_old_module_is_not_root_fallback(self):
  r=c.Result(0,b"Result: Bundle[{}]",b"","",18)
  self.assertEqual(c.failure_state(r,"provider"),"PROVIDER_PROTOCOL_UNAVAILABLE")
if __name__=="__main__":unittest.main()
