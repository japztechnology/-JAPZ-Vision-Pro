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
if __name__=="__main__":unittest.main()
