<?php

Phar::loadPhar('/usr/bin/composer', 'composer.phar');
require 'phar://composer.phar/vendor/autoload.php';

use Composer\Package\Loader\ArrayLoader;
use Composer\Repository\PlatformRepository;
use Composer\Util\Filesystem;

function oracle_warn(string $path, string $message): void
{
    fwrite(STDERR, "composer oracle: $path: $message\n");
}

function read_json(string $file): array
{
    $text = @file_get_contents($file);
    if ($text === false) {
        throw new RuntimeException('cannot read the file');
    }
    $document = json_decode($text, true, 512, JSON_THROW_ON_ERROR);
    if (!is_array($document) || array_is_list($document) && $document !== []) {
        throw new RuntimeException('the document is not an object');
    }
    return $document;
}

function exact_php_version($version): ?string
{
    if (!is_string($version)) {
        return null;
    }
    $version = trim($version);
    if (str_starts_with($version, 'v')) {
        $version = substr($version, 1);
    }
    return preg_match('/^[0-9]+(\.[0-9]+)*$/', $version) ? $version : null;
}

function package_role($package): string
{
    if ($package->getDistType() === 'path') {
        return 'project';
    }
    $url = $package->getDistUrl();
    if ($url !== null && Filesystem::isLocalPath($url)) {
        return 'other';
    }
    if ($package->isDev()) {
        return 'other';
    }
    return 'package';
}

function exact_version(string $pretty): string
{
    return preg_match('/^[vV][0-9]/', $pretty) ? substr($pretty, 1) : $pretty;
}

function scan(string $repo, string $path, array &$records): void
{
    $lock = read_json("$repo/$path");
    $directory = dirname($path) === '.' ? '' : dirname($path) . '/';
    $manifest = null;
    if (is_file("$repo/{$directory}composer.json")) {
        try {
            $manifest = read_json("$repo/{$directory}composer.json");
        } catch (Throwable $error) {
            oracle_warn("{$directory}composer.json", $error->getMessage());
        }
    }
    $loader = new ArrayLoader(null, true);
    $entries = [];
    foreach (['packages', 'packages-dev'] as $section) {
        foreach ($lock[$section] ?? [] as $config) {
            if (!is_array($config) || !is_string($config['name'] ?? null) || !is_string($config['version'] ?? null) || $config['name'] === '' || $config['version'] === '') {
                continue;
            }
            $package = $loader->load($config);
            $entries[] = ['package' => $package, 'role' => package_role($package), 'version' => exact_version($package->getPrettyVersion())];
        }
    }
    $by_name = [];
    $providers = [];
    foreach ($entries as $index => $entry) {
        $by_name[$entry['package']->getName()] ??= $index;
    }
    foreach ($entries as $index => $entry) {
        if ($entry['role'] !== 'package') {
            continue;
        }
        foreach (array_merge($entry['package']->getReplaces(), $entry['package']->getProvides()) as $link) {
            $providers[$link->getTarget()][$index] = true;
        }
    }
    $resolve = function (string $name) use ($by_name, $entries, $providers): array {
        if (PlatformRepository::isPlatformPackage($name) || !str_contains($name, '/')) {
            return [];
        }
        if (array_key_exists($name, $by_name)) {
            return $entries[$by_name[$name]]['role'] === 'package' ? [$by_name[$name]] : [];
        }
        return array_keys($providers[$name] ?? []);
    };
    $key = fn (int $index): string => $entries[$index]['package']->getName() . '@' . $entries[$index]['version'];
    $direct = [];
    if ($manifest !== null) {
        foreach (['require', 'require-dev'] as $section) {
            if (!is_array($manifest[$section] ?? null)) {
                continue;
            }
            foreach (array_keys($manifest[$section]) as $name) {
                foreach ($resolve(strtolower((string) $name)) as $target) {
                    $direct[$key($target)] = true;
                }
            }
        }
        foreach ($entries as $entry) {
            if ($entry['role'] !== 'project') {
                continue;
            }
            foreach ($entry['package']->getRequires() as $link) {
                foreach ($resolve($link->getTarget()) as $target) {
                    $direct[$key($target)] = true;
                }
            }
        }
    }
    $seen = [];
    foreach ($entries as $index => $entry) {
        if ($entry['role'] !== 'package') {
            continue;
        }
        $name = $entry['package']->getName();
        if (!isset($seen[$key($index)])) {
            $seen[$key($index)] = true;
            $direct_text = $manifest === null ? '' : (isset($direct[$key($index)]) ? 'true' : 'false');
            $records[] = "node\tpackage\tPackagist\t$name\t{$entry['version']}\t$direct_text\t$path";
        }
        foreach ($entry['package']->getRequires() as $link) {
            foreach ($resolve($link->getTarget()) as $target) {
                if ($target !== $index) {
                    $records[] = "edge\tPackagist\t{$key($index)}\t{$key($target)}\t$path";
                }
            }
        }
    }
    $override = exact_php_version($lock['platform-overrides']['php'] ?? null);
    $configured = $manifest === null ? null : exact_php_version($manifest['config']['platform']['php'] ?? null);
    $platform = exact_php_version($lock['platform']['php'] ?? null);
    if ($override !== null) {
        $records[] = "node\truntime\truntime\tphp\t$override\t\t$path";
    } elseif ($configured !== null) {
        $records[] = "node\truntime\truntime\tphp\t$configured\t\t{$directory}composer.json";
    } elseif ($platform !== null) {
        $records[] = "node\truntime\truntime\tphp\t$platform\t\t$path";
    }
}

if ($argc < 2) {
    fwrite(STDERR, "usage: composer-oracle.php <repo dir> <composer.lock path>...\n");
    exit(2);
}
$records = [];
foreach (array_slice($argv, 2) as $path) {
    try {
        scan($argv[1], $path, $records);
    } catch (Throwable $error) {
        oracle_warn($path, $error->getMessage());
    }
}
foreach ($records as $record) {
    echo $record, "\n";
}
