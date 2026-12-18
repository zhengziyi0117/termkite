# Verified jump routes and loopback forwarding

**Jump hosts.** In the host editor, choose a saved host under **Connect via**.
Connect the jump hosts in order first; only a live SSH session with a verified
fingerprint can carry the next connection (maximum three hops). The target
performs a fresh key exchange and authentication. Changing the hop or its key
produces a separate target trust record. A missing, changed, circular or
disconnected route fails; TermKite never retries it directly. Credentials are
sent to the matching SSH endpoint, not passed to a shell/ProxyCommand.

**Forwarding.** Open the connected terminal’s tools, choose **Port forwarding**,
choose where to listen, enter two ports and tap **Open listener**. Port 0 selects
a free listening port. The list shows the actual binding. The listener and
destination are always IPv4 `127.0.0.1`; there is no SOCKS, wildcard binding,
arbitrary destination or automatically restored listener. A session may own up
to eight listeners. Stopping a listener also ends its active flows.

- **Device → host** uses SSH direct TCP channels to the host’s loopback service.
  Other apps on the device can connect to the local port.
- **Host → device** uses the matching, previously installed and verified TermKite
  host executable over a foreground SSH channel. This route serves clients in
  sequence (one active connection per listener, not HTTP parallel fan-out).
  Other users on the host can connect to the host port. It does **not** use
  `sshd`'s remote listener, whose `GatewayPorts` policy can override the
  requested bind address. If the verified executable is unavailable, the
  request fails without installing software or falling back to a public bind.

Neither route is started during discovery or SSH login. Close the SSH session to
remove all its listeners. These are loopback conveniences, not authenticated
access controls between local OS users/apps; do not expose a sensitive service
without its own authentication.
