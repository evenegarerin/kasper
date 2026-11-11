import 'dart:io';

import 'package:pub_semver/pub_semver.dart';
import 'package:pubspec_parse/pubspec_parse.dart';
import 'package:yaml/yaml.dart';

final records = <String>[];

void warn(String path, Object message) => stderr.writeln('pub oracle: $path: $message');

void add(String name, String version, String direct, String path) =>
    records.add(['node', 'package', 'Pub', name.toLowerCase(), version, direct, path].join('\t'));

bool isPubDev(Object? url) {
  if (url == null) return true;
  var text = url.toString().trim();
  while (text.endsWith('/')) {
    text = text.substring(0, text.length - 1);
  }
  return text == 'https://pub.dev' || text == 'https://pub.dartlang.org';
}

String directness(Object? dependency) => switch (dependency) {
      'direct main' || 'direct dev' || 'direct overridden' => 'true',
      'transitive' => 'false',
      _ => '',
    };

void scanLock(String repo, String path) {
  final document = loadYaml(File('$repo/$path').readAsStringSync(), sourceUrl: Uri.file(path));
  if (document == null) return;
  if (document is! YamlMap) throw FormatException('the document is not a map');
  final packages = document['packages'];
  if (packages == null) return;
  if (packages is! YamlMap) throw FormatException('packages is not a map');
  for (final entry in packages.entries) {
    final fields = entry.value;
    if (fields is! YamlMap || fields['source'] != 'hosted') continue;
    final description = fields['description'];
    if (!isPubDev(description is YamlMap ? description['url'] : null)) continue;
    final version = Version.parse(fields['version'].toString()).toString();
    add(entry.key.toString(), version, directness(fields['dependency']), path);
  }
}

void scanManifest(String repo, String path) {
  final pubspec = Pubspec.parse(File('$repo/$path').readAsStringSync(), sourceUrl: Uri.file(path), lenient: true);
  for (final dependencies in [pubspec.dependencies, pubspec.devDependencies, pubspec.dependencyOverrides]) {
    for (final entry in dependencies.entries) {
      final dependency = entry.value;
      if (dependency is! HostedDependency || !isPubDev(dependency.hosted?.url)) continue;
      final constraint = dependency.version;
      add(entry.key, constraint is Version ? constraint.toString() : '', 'true', path);
    }
  }
}

void main(List<String> arguments) {
  if (arguments.length < 2) {
    stderr.writeln('usage: pub-oracle lock|manifest <repo dir> <path>...');
    exit(2);
  }
  final mode = arguments[0];
  final repo = arguments[1];
  for (final path in arguments.skip(2)) {
    try {
      if (mode == 'lock') {
        scanLock(repo, path);
      } else {
        scanManifest(repo, path);
      }
    } on Exception catch (error) {
      warn(path, error);
    }
  }
  stdout.write(records.map((record) => '$record\n').join());
}
