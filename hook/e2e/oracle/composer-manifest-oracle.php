<?php

Phar::loadPhar('/usr/bin/composer', 'composer.phar');
require 'phar://composer.phar/vendor/autoload.php';

use Composer\Repository\PlatformRepository;
use Composer\Semver\Constraint\Constraint;
use Composer\Semver\VersionParser;

function oracle_warn(string $path, string $message): void
{
    fwrite(STDERR, "composer manifest oracle: $path: $message\n");
}

function exact_constraint_version(VersionParser $parser, $constraint): string
{
    if (!is_string($constraint)) {
        return '';
    }
    try {
        $parsed = $parser->parseConstraints($constraint);
    } catch (Throwable $error) {
        return '';
    }
    if (!$parsed instanceof Constraint || $parsed->getOperator() !== '==') {
        return '';
    }
    if (VersionParser::parseStability($parsed->getPrettyString() ?? $constraint) === 'dev' || str_starts_with($parsed->getVersion(), 'dev-')) {
        return '';
    }
    $text = trim($constraint);
    $text = preg_replace('/@[a-zA-Z]+$/', '', $text);
    $text = trim(ltrim($text, '='));
    return preg_replace('/^[vV](?=[0-9])/', '', $text);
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

function scan(VersionParser $parser, string $repo, string $path, array &$records): void
{
    try {
        $document = json_decode((string) @file_get_contents("$repo/$path"), true, 512, JSON_THROW_ON_ERROR);
    } catch (Throwable $error) {
        oracle_warn($path, $error->getMessage());
        return;
    }
    if (!is_array($document)) {
        return;
    }
    $declared = [];
    foreach (['require', 'require-dev'] as $section) {
        if (!isset($document[$section]) || !is_array($document[$section])) {
            continue;
        }
        foreach ($document[$section] as $name => $constraint) {
            $name = strtolower((string) $name);
            if (PlatformRepository::isPlatformPackage($name) || !str_contains($name, '/')) {
                continue;
            }
            $declared[$name] = $constraint;
        }
    }
    foreach ($declared as $name => $constraint) {
        $version = exact_constraint_version($parser, $constraint);
        $records[] = "node\tpackage\tPackagist\t$name\t$version\ttrue\t$path";
    }
    $php = exact_php_version($document['config']['platform']['php'] ?? null);
    if ($php !== null) {
        $records[] = "node\truntime\truntime\tphp\t$php\t\t$path";
    }
}

$repo = $argv[1];
$records = [];
$parser = new VersionParser();
foreach (array_slice($argv, 2) as $path) {
    scan($parser, $repo, $path, $records);
}
echo implode('', array_map(fn ($record) => "$record\n", $records));
