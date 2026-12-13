import unittest
import onvif_local as o
class DiscoveryTests(unittest.TestCase):
    def test_discovery(self):
        raw=b'<Envelope><ProbeMatch><Scopes>onvif://www.onvif.org/name/Office%20NVR</Scopes><XAddrs>http://192.168.1.20/onvif/device_service</XAddrs></ProbeMatch></Envelope>'
        self.assertEqual(o.parse_discovery(raw,"192.168.1.20")[0]["name"],"Office NVR")
        self.assertEqual(o.parse_discovery(raw,"192.168.1.21"),[])
    def test_invalid(self):
        for uri in ("http://8.8.8.8/x","http://user@192.168.1.20/x","http://192.168.1.21/x"):
            with self.assertRaises(ValueError):o.safe_endpoint(uri,"192.168.1.20")
        with self.assertRaises(ValueError):o.parse_xml(b'<!DOCTYPE e><e/>')
        with self.assertRaises(ValueError):o.stream_url("rtsp://192.168.1.21/live","192.168.1.20","a","b")
    def test_encode(self):
        self.assertEqual(o.stream_url("rtsp://192.168.1.20/live","192.168.1.20","a@b","p:/?"),"rtsp://a%40b:p%3A%2F%3F@192.168.1.20:554/live")
    def test_adapters(self):
        rows=[{"InterfaceAlias":"Ethernet","IPAddress":"10.0.0.10","PrefixLength":16},{"InterfaceAlias":"Wi-Fi","IPAddress":"192.168.1.23","PrefixLength":24},{"InterfaceAlias":"Loopback","IPAddress":"127.0.0.1","PrefixLength":8}]
        result=o.parse_adapters(rows)
        self.assertEqual(result[0]["name"],"Wi-Fi")
        self.assertEqual(len(result),2)
        self.assertEqual(str(o.scan_network(result[1])),"10.0.0.0/24")
        self.assertEqual(str(o.scan_network({"ip":"192.168.1.130","prefix":25})),"192.168.1.128/25")
    def test_probes(self):
        self.assertIn(b"tds:Device",o.probe_message("tds:Device"))
        self.assertNotIn(b"<d:Types>",o.probe_message(""))
    def test_explicit_other_subnet(self):
        from unittest.mock import patch
        import threading
        with patch.object(o,"candidate_ports",return_value=[554]) as probe:
            rows=o.check_device_ip("10.255.254.1",threading.Event())
            self.assertEqual(rows[0]["ip"],"10.255.254.1")
            self.assertEqual(rows[0]["kind"],"Candidate")
            self.assertIsNone(probe.call_args.args[1])
        with self.assertRaises(ValueError):o.check_device_ip("8.8.8.8",threading.Event())
    def test_vendor_profiles(self):
        rows=o.vendor_profiles("10.255.254.91",554,"Hikvision",2,"user","p@ss")
        self.assertTrue(rows[1]["url"].endswith("/Streaming/channels/201"))
        self.assertTrue(rows[1]["sub"].endswith("/Streaming/channels/202"))
        rows=o.vendor_profiles("10.255.254.91",554,"Dahua",1,"user","p@ss")
        self.assertTrue(rows[0]["url"].endswith("channel=1&subtype=0"))
        with self.assertRaises(ValueError):o.vendor_profiles("8.8.8.8",554,"Dahua",1,"u","p")
if __name__=="__main__":unittest.main()
