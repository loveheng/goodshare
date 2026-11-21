// PDF 提取 golden 生成器（T2.6 对拍向量；一次性工具，goldens 重生成时复跑）。
//
// 生成同源夹具（package:pdf 产出）→ 走 Dart 侧 PdfNormalizer（pdfrx/pdfium 真提取）
// → 把「夹具 PDF + Dart 提取结果（markdown + meta）」落盘为 Kotlin 镜像测试的 golden。
// 用法：仓库根执行 `dart run tool/pdf_golden.dart`（native assets 钩子自动备 pdfium）。
import 'dart:convert';
import 'dart:typed_data';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pdf/pdf.dart';
import 'package:pdf/widgets.dart' as pw;
import 'package:goodshare/doc/pdf_to_md.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(() {
    // pdfrx 桌面初始化经 path_provider 取字体缓存目录——测试替身（share_intake_pdf_test 同款）
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(
      const MethodChannel('plugins.flutter.io/path_provider'),
      (call) async => (await Directory.systemTemp.createTemp('pdf_golden')).path,
    );
  });
  test('生成 PDF 提取 golden（sample.pdf + expected.json）', () async {
  final outDir = Directory('native/core/src/test/resources/pdf_golden');
  await outDir.create(recursive: true);

  // 1. 生成夹具 PDF：标题样行（序号+全大写）+ 普通段落 + 中文行——覆盖启发式三分支
  final fontBytes = File('assets/fonts/DroidSansFallbackFull.ttf').readAsBytesSync();
  final cjkFont = pw.Font.ttf(ByteData.view(Uint8List.fromList(fontBytes).buffer));
  final doc = pw.Document();
  doc.addPage(
    pw.MultiPage(
      pageFormat: PdfPageFormat.a4,
      build: (ctx) => [
        pw.Text('1. Quarterly Report Draft', style: const pw.TextStyle(fontSize: 14)),
        pw.SizedBox(height: 8),
        pw.Text('This paragraph contains regular sentence text for the body block.'),
        pw.SizedBox(height: 8),
        pw.Text('二、验收结论与后续工作', style: pw.TextStyle(fontSize: 14, font: cjkFont)),
        pw.SizedBox(height: 8),
        pw.Text('中文正文段落，验证 pdfium 对 CJK 文本层的提取保真。', style: pw.TextStyle(fontSize: 12, font: cjkFont)),
      ],
    ),
  );
  final pdfPath = '${outDir.path}/sample.pdf';
  await File(pdfPath).writeAsBytes(await doc.save());

  // 2. Dart 侧真提取（pdfrx → pdfium）
  final n = PdfNormalizer();
  final result = await n.normalizePath(pdfPath);

  // 3. golden 落盘（markdown + meta 逐字段）
  final golden = {
    'markdown': result.markdown,
    'meta': result.meta.toJson(),
  };
  await File('${outDir.path}/expected.json')
      .writeAsString(const JsonEncoder.withIndent('  ').convert(golden));
  stdout.writeln('sample.pdf + expected.json written to $outDir');
  stdout.writeln('chars=${result.meta.chars} degraded=${result.meta.degradedBlocks}');
  });
}
