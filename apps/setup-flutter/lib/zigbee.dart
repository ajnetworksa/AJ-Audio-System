import 'package:flutter/material.dart';
import 'api.dart';
import 'ui.dart';

/// Zigbee radio of one panel (AJ Panel 0.17.1+): is it the coordinator (Home Assistant / Zigbee2MQTT use it) or a router
/// that extends another coordinator's network – and, for a router, which network it joined. Leave / search again here.
/// Changing the radio firmware itself stays a PC job (tools\zigbee_fw.bat, docs/zigbee.md).
class ZigbeePage extends StatefulWidget {
  final String name, ip, token;
  const ZigbeePage({super.key, required this.name, required this.ip, required this.token});
  @override
  State<ZigbeePage> createState() => _ZigbeePageState();
}

class _ZigbeePageState extends State<ZigbeePage> {
  Map<String, dynamic>? z;
  String? error;
  bool busy = true;

  @override
  void initState() {
    super.initState();
    load();
  }

  Future<void> load({String? cmd}) async {
    setState(() => busy = true);
    try {
      z = await PanelApi.zigbee(widget.ip, widget.token, cmd: cmd);
      error = null;
      if (cmd != null && mounted) {
        final a = '${z?['answer'] ?? ''}'.trim();
        toast(context, a.isEmpty ? 'Sent' : a);
      }
    } catch (e) {
      error = '$e';
    }
    if (mounted) setState(() => busy = false);
  }

  String get role => '${z?['role'] ?? ''}';

  String get roleText => switch (role) {
        'router' => 'Router – extends another coordinator\'s network',
        'coordinator' => 'Coordinator – in use by Home Assistant / Zigbee2MQTT',
        'waiting' => 'Coordinator firmware – nothing connected yet',
        'off' => 'Zigbee bridge is off on this panel',
        _ => '…',
      };

  Future<void> leave() async {
    if (!await confirm(context, 'Leave the Zigbee network?',
        '${widget.name} leaves its network and joins the next coordinator that has "Permit join" open. '
        'Open Permit join only on the right coordinator.',
        ok: 'Leave')) return;
    await load(cmd: 'network leave');
  }

  @override
  Widget build(BuildContext context) {
    final detail = '${z?['detail'] ?? ''}'.trim();
    return AjPage(
      title: 'Zigbee radio',
      subtitle: '${widget.name} · ${widget.ip}',
      onRefresh: load,
      children: [
        if (busy) const Padding(padding: EdgeInsets.all(12), child: LinearProgressIndicator()),
        if (error != null) Glass(child: Text(error!, style: const TextStyle(color: C.sub))),
        if (z != null) ...[
          const Label('Radio'),
          Glass(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(roleText, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600)),
              if (detail.isNotEmpty) Padding(padding: const EdgeInsets.only(top: 8), child: Text(detail, style: const TextStyle(color: C.sub, height: 1.4))),
              Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text('Bridge: ${z?['bridge'] ?? ''} · ${z?['serial'] ?? ''}', style: const TextStyle(color: C.sub, fontSize: 12.5)),
              ),
            ]),
          ),
          if (role == 'router') ...[
            const Label('Network'),
            OutlineBtn(label: 'Check network', icon: Icons.hub_outlined, onPressed: busy ? null : () => load(cmd: 'network status')),
            const SizedBox(height: 10),
            OutlineBtn(label: 'Search for an open network now', icon: Icons.wifi_tethering, onPressed: busy ? null : () => load(cmd: 'network steer')),
            const SizedBox(height: 10),
            OutlineBtn(label: 'Leave network – join a new coordinator', icon: Icons.logout, onPressed: busy ? null : leave),
          ],
          const Padding(
            padding: EdgeInsets.only(top: 16),
            child: Text('Coordinator ⇄ router (new radio firmware) is changed from a PC with tools\\zigbee_fw.bat.',
                style: TextStyle(color: C.sub, fontSize: 13)),
          ),
        ],
      ],
    );
  }
}
