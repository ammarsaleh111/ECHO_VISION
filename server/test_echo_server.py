import base64
import http.client
import json
import threading
import unittest

from server.echo_server import EchoServer, validate_visuals, verify_dimensions


# Small synthetic header for testing framing. The live provider handles full JPEG decoding.
JPEG = bytes.fromhex("ffd8ffc0000b080001000101011100ffd9")
VALID = {
    "visuals": [
        {"kind": "graph", "box": [.1, .2, .6, .8],
         "summary": "The line rises toward the right.",
         "details": ["Distance is on the vertical axis.", "Time is on the horizontal axis."]}
    ]
}


class ProtocolTest(unittest.TestCase):
    def setUp(self):
        self.inputs = []
        self.token = "test-fixture-without-credentials"
        self.server = EchoServer(("127.0.0.1", 0), self.provider, self.token, hourly_limit=1)
        self.thread = threading.Thread(target=self.server.serve_forever)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()

    def provider(self, image, language):
        self.inputs.append((image, language))
        return VALID

    def send(self, payload, token=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=3)
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        try:
            connection.request("POST", "/v1/analyze", json.dumps(payload), headers)
            response = connection.getresponse()
            return response.status, response.read()
        finally:
            connection.close()

    @staticmethod
    def payload():
        return {"image": base64.b64encode(JPEG).decode(), "language": "ar"}

    def test_progress_and_visual_are_streamed_in_order(self):
        status, body = self.send(self.payload(), self.token)
        self.assertEqual(status, 200)
        first, second = [json.loads(line) for line in body.splitlines()]
        self.assertEqual(first, {"version": 1, "type": "stage", "stage": "visuals"})
        self.assertEqual(second, {"version": 1, "type": "complete", **VALID})
        self.assertEqual(self.inputs, [(self.payload()["image"], "ar")])

    def test_unauthorized_input_never_reaches_provider(self):
        self.assertEqual(self.send(self.payload(), "wrong")[0], 401)
        self.assertEqual(self.inputs, [])

    def test_invalid_image_never_reaches_provider(self):
        self.assertEqual(self.send({"language": "en", "image": "broken"}, self.token)[0], 400)
        self.assertEqual(self.inputs, [])

    def test_global_budget_caps_requests(self):
        self.assertEqual(self.send(self.payload(), self.token)[0], 200)
        self.assertEqual(self.send(self.payload(), self.token)[0], 429)
        self.assertEqual(len(self.inputs), 1)


class ValidationTest(unittest.TestCase):
    def test_outside_and_degenerate_bounds_are_dropped(self):
        graph = VALID["visuals"][0]
        response = {"visuals": [dict(graph, box=[0, .2, .5, 1.1]),
                                dict(graph, box=[.1, .2, .1, .8]),
                                dict(graph, box=[0, 0, float("nan"), .8]), graph]}
        self.assertEqual(validate_visuals(response), [graph])

    def test_dimension_limit_is_enforced(self):
        invalid = JPEG[:7] + bytes.fromhex("010007d0") + JPEG[11:]
        with self.assertRaises(ValueError):
            verify_dimensions(invalid)


if __name__ == "__main__":
    unittest.main()
