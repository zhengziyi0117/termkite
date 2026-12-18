"""Actual foreground host helper with only an ephemeral 127.0.0.1 socket; no SSH daemon/host."""
import os,socket,struct,subprocess,unittest,selectors
def take(stream,n):
    data=b""
    while len(data)<n:
        part=stream.read(n-len(data))
        if not part:raise EOFError()
        data+=part
    return data
class LoopbackTests(unittest.TestCase):
    def test_serial_clients_half_close_and_ssh_loss(self):
        p=subprocess.Popen([os.environ["TERMKITE_QA_BIN"],"--forward-loopback","0"],stdin=subprocess.PIPE,stdout=subprocess.PIPE)
        try:
            self.assertEqual(take(p.stdout,5),b"TKRL\1");port=struct.unpack("!H",take(p.stdout,2))[0]
            def frame():
                n=struct.unpack("!H",take(p.stdout,2))[0]
                return (n,take(p.stdout,n) if 0<n<=16384 else b"")
            def send(data):p.stdin.write(struct.pack("!H",len(data))+data);p.stdin.flush()
            for sample in (b"first",b"second"):
                with socket.create_connection(("127.0.0.1",port),timeout=2) as sock:
                    self.assertEqual(frame()[0],65535)
                    sock.sendall(sample);sock.shutdown(socket.SHUT_WR)
                    self.assertEqual(frame()[1],sample);self.assertEqual(frame()[0],0)
                    send(b"reply");send(b"");self.assertEqual(sock.makefile("rb").read(),b"reply")
                    self.assertEqual(frame()[0],65534)
            p.stdin.close();p.wait(timeout=2)
            with self.assertRaises(OSError):socket.create_connection(("127.0.0.1",port),timeout=1)
        finally:
            if p.poll() is None:p.kill();p.wait(timeout=2)
            if not p.stdin.closed:p.stdin.close()
            p.stdout.close()
