# Away from home

You can skip this setup. Sally Local Drive works on home Wi-Fi without a VPN or any cloud account. The Windows PC holds your files and needs to be awake, online and running the receiver with its backup disk connected.

## Set up once

1. Pair the Android app with your Windows receiver at home. Confirm that Gallery loads and a small backup works.
2. Follow the [Tailscale quickstart](https://tailscale.com/docs/how-to/quickstart) on the PC and Android phone. Connect them to the same private network. Use your own login. Give other family members individual access only to the devices and ports they need. Sally accounts still control library access.
3. Copy the **Windows PC's** Tailscale IPv4 address from its Tailscale device list. It looks like 100.x.x.x. Keep the home address in the Backup tab unchanged.
4. On the phone open **Settings → Away from home**. Turn it on, paste the address and optionally check **Allow mobile data for files and automatic backups**. Tap **Save and test connection**. This saves the choice even if the test fails. The test checks the paired PC certificate and device sign-in.
5. To verify cellular access, turn phone Wi-Fi off with mobile data and Tailscale on. Test again, open Gallery, then try a small backup. The existing backup schedule applies. **Enable and back up now** also requests an immediate run. The mobile option applies to the entire selection, including videos. Your carrier may charge for transfers.
6. For browser access on another authorized VPN device, open https://YOUR-PC-TAILSCALE-IP:8766/ and verify the certificate against the receiver before signing in. Local links and VPN links require the corresponding network.

## How it chooses a connection

- On Wi-Fi without an active VPN, Sally uses the saved home address. With a VPN connected and a remote address saved, it prefers the private VPN address. If you leave home on another Wi-Fi network, keep Tailscale connected.
- Without Wi-Fi, the phone requires all three conditions. The address must be saved, Android must report an active VPN, and mobile transfers must be enabled. If another VPN is running, switch to Tailscale. Some VPNs obscure the underlying connection type.
- To stop cellular use, uncheck mobile data and save. To clear the remote address, turn **Away from home** off. Disconnect Tailscale separately if desired. The Android setting controls this app's connection choice. It does not remove network access from other devices.
- If a transfer stops, retry the same file. Uploads use the receiver's partial copy. Restores use Android's temporary cache when available and verify the complete file before saving. Clearing cache removes download progress.
- If the test fails, verify that both machines are connected, the address belongs to the paired PC, and your firewall and VPN rules allow this phone to reach TCP 8765. TCP 8766 is for the optional browser. Keep both ports off the public internet. Do not configure router port forwarding.
