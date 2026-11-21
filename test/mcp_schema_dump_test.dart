import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:goodshare/mcp/tools.dart';

/// T3.7 对照法 #10（native-rewrite）：Dart 侧 toolSchemas() 权威 dump。
/// 门禁判定工具（评估 §7 冻结开口口径：对照法对拍必需件）；非功能面，Flutter 冻结不受影响。
void main() {
  test('schema dump → build/mcp_schema_dump_dart.json', () {
    final dump = jsonEncode(toolSchemas());
    final f = File('build/mcp_schema_dump_dart.json');
    f.createSync(recursive: true);
    f.writeAsStringSync(dump);
    // eslint 禁 print？测试 stdout 捕获不稳，落文件 + 一行确认
    expect(f.existsSync(), isTrue);
  });
}
