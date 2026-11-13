import type { Translations } from '../types';

export const landing: Translations['landing'] = {
  header: {
    home: 'Kasper-Startseite',
    sections: 'Seitenabschnitte',
    how: 'Ablauf',
    sent: 'Daten',
    watched: 'Überwachung',
    setup: 'Einrichtung',
    login: 'Anmelden',
    register: 'Konto erstellen',
    openApp: 'Zur App',
    signedIn: 'Angemeldet als {{email}}',
  },
  trust: {
    metadata: 'Nur Metadaten, nie Quellcode',
    pinned: 'Hook per SHA-256 gepinnt',
    email: 'Tägliche Warnungen per Mail',
  },
  hero: {
    eyebrow: 'Ein Pre-Push-Hook, der dranbleibt',
    line1: 'Einmal pushen.',
    line2: 'Gewarnt, sobald',
    highlight: 'es brennt.',
    lead: 'Ob npm, Python, Java, Go, Rust, PHP, Ruby oder .NET: Ein Git-Pre-Push-Hook schickt Kasper die Dependencies deiner Projekte. Kasper prüft sie jeden Tag. Trifft eine davon ein neuer Sicherheitshinweis oder ihr End of Life, hast du noch am selben Tag eine Mail. Auch wenn du nie wieder pushst.',
    cta: 'Konto erstellen',
    seeHook: 'Hook ansehen',
  },
  how: {
    eyebrow: 'So funktioniert’s',
    title: 'Ein Hook beim Push. Ein Licht, das brennen bleibt.',
    lead: 'Einmal einrichten, fertig. Das Erinnern übernimmt Kasper.',
    steps: {
      push: {
        when: 'Bei git push',
        title: 'Der Hook springt an',
        body: 'Git ruft den Pre-Push-Hook auf. Der lädt das Kasper-Skript und startet es nur, wenn sein SHA-256 zum gepinnten Hash passt.',
      },
      map: {
        when: 'Auf deinem Rechner',
        title: 'Dein Stack wird kartiert',
        body: 'Das Skript liest die Dependency-Dateien im gepushten Commit und baut daraus einen Graphen deiner Pakete. Dein Code bleibt bei dir.',
      },
      file: {
        when: 'Abgelegt',
        title: 'Kasper führt Buch',
        body: 'Für jeden Branch speichert Kasper die Technologieliste und gleicht sie jeden Tag mit neuen Sicherheitshinweisen und End-of-Life-Terminen ab.',
      },
      later: {
        when: 'Monate später',
        title: 'Kasper meldet sich',
        body: 'Kommt ein neuer Sicherheitshinweis oder ein End-of-Life-Termin, liegt noch am selben Tag eine Mail in deinem Postfach. Auch wenn seitdem keiner gepusht hat.',
      },
    },
  },
  privacy: {
    eyebrow: 'Was gesendet wird',
    title: 'Kasper liest deine Dependency-Liste. Nicht deinen Code.',
    local: {
      title: 'Das Skript läuft bei dir',
      body: 'Es liest die Dependency-Dateien in dem Commit, den du pushst ({{files}}), und sendet pro Branch eine CycloneDX-Stückliste: Namen und exakte Versionen von Bibliotheken, Container-Images und Laufzeitumgebungen, die Datei, in der sie jeweils stehen, und was wovon abhängt. Dazu kommen Repository-Name und Remote-URL, Branch, Commit, deine Commit-E-Mail sowie Betriebssystem und CPU-Architektur deines Rechners. Dein Quellcode bleibt auf deinem Rechner.',
    },
    pinned: {
      title: 'Per SHA-256-Hash gepinnt',
      body: 'Ändert sich irgendwann, was wir ausliefern, stoppt dein Push. Statt etwas auszuführen, das du nie abgesegnet hast.',
    },
    caption: 'Das sendet ein Push, einmal pro Branch (gekürzt)',
    exampleLabel: 'Beispiel für die Anfrage, die ein Push sendet',
  },
  watched: {
    eyebrow: 'Was überwacht wird',
    title: 'Worauf dein Build baut',
    lead: 'Kasper merkt sich die Technologieliste jedes Branches und gleicht sie jeden Tag mit neuen Sicherheitshinweisen und End-of-Life-Terminen ab: deine Bibliotheken, die Laufzeitumgebungen darunter, deine Container-Base-Images und die GitHub Actions in deinen Pipelines. Keine Mail pro Push: Kasper meldet sich nur, wenn etwas Neues auftaucht, gebündelt in einer Warnung am Tag. Pro Repository lässt sich das abschalten.',
    packages: {
      label: 'Bibliotheken',
      note: 'Jedes Lockfile im Commit, von {{npmLock}} bis {{cargoLock}}, als kompletter Baum: Die Dependency, die du nie ausgesucht hast, ist meist die mit dem Sicherheitshinweis. Kein Lockfile? Dann zählt das Manifest.',
    },
    runtime: {
      label: 'Laufzeitumgebungen',
      note: 'Node, Python, Java, Go, .NET und mehr, direkt aus den Versionsdateien und Build-Configs im Commit. End-of-Life-Termine zählen so viel wie Sicherheitshinweise: Danach gibt es keine Security-Fixes mehr.',
    },
    images: {
      label: 'Container-Images und Actions',
      note: 'Base-Images aus deinen Dockerfiles und Compose-Dateien, dazu jede GitHub Action, die deine Workflows einbinden. Beides läuft in deinem Build, also behält Kasper beides im Blick.',
    },
    findingsTitle: 'Befunde, klar benannt',
    findingsBody: 'Sicherheitshinweise kommen mit Schweregrad. End of Life bekommt ein eigenes Label, denn da geht es um Zeit, nicht um Schwere.',
  },
  cta: {
    title: 'Heute einrichten. Von Kasper hören, wenn’s drauf ankommt.',
    lead: 'Fünf Minuten pro Repository. Kein CI-Umbau, keine App zum Installieren.',
    button: 'Konto erstellen',
  },
  footer: {
    login: 'Anmelden',
    register: 'Konto erstellen',
    setup: 'Einrichtung',
    copyright: '© {{year}} Progeek',
  },
  watchLog: {
    label: 'Beispiel: Was Kasper dir mit der Zeit zu einem Repository schickt',
    caption: 'Wachprotokoll',
    alertPrefix: 'Warnmail:',
    footer: 'Beispiel-Repository, keine echten Daten.',
    day: 'Tag {{day}}',
    push: { detail: 'Hook besteht den Hash-Check und sendet die Dependency-Liste' },
    dashboard: { title: 'Status im Dashboard', detail: '2 Sicherheitshinweise, kein End of Life. Schon beim Push bekannt, also keine Mail' },
    quiet: { title: 'Seitdem kein Push', detail: 'Deine Technologieliste bleibt gespeichert und wird weiter geprüft' },
    eol: { title: '{{name}} ist jetzt End of Life', detail: 'Direkte Dependency in {{file}}' },
    advisory: { title: 'Neuer Sicherheitshinweis: {{name}}', detail: 'Transitiv, über ein Paket, das du nie ausgesucht hast' },
  },
  setup: {
    eyebrow: 'Einrichtung',
    title: 'Fünf Minuten, einmal pro Repository',
    lead: 'Kein CI-Umbau, keine App zum Installieren. Git startet den Hook vor jedem Push. Er braucht nur bash, git, curl und die üblichen Unix-Tools und läuft damit unter Linux, macOS und in Git Bash unter Windows.',
    stepPrefix: 'Schritt {{n}}:',
    steps: {
      account: {
        title: 'Konto erstellen',
        body: '<anchor>Registrier dich</anchor> und öffne den Bestätigungslink, den wir dir mailen.',
      },
      token: {
        title: 'Token erstellen',
        body: 'Erstell unter <strong>Einstellungen → API-Tokens</strong> einen pro Rechner. Er wird nur einmal angezeigt, also gleich kopieren.',
      },
      git: {
        title: 'Token in Git hinterlegen',
        body: 'Führ <cmd>{{command}}</cmd> aus',
      },
      email: {
        title: 'Commit-E-Mail prüfen',
        body: '<cmd>{{command}}</cmd> muss eine bestätigte Adresse in deinem Konto sein. Weitere Adressen fügst du in den Einstellungen hinzu.',
      },
      hook: {
        title: 'Hook installieren',
        body: 'Füg das Snippet in <cmd>{{file}}</cmd> ein (eine neue Datei beginnt mit <cmd>{{shebang}}</cmd>, danach <cmd>{{chmod}}</cmd> ausführen)',
      },
    },
    snippet: {
      unavailableTitle: 'Das Hook-Snippet ist gerade nicht verfügbar',
      failedTitle: 'Das Hook-Snippet ließ sich nicht laden',
      devUnavailable: 'In dieser Dev-Umgebung gibt es noch keinen veröffentlichten Hook. Führ <cmd>{{command}}</cmd> aus und lade die Seite dann neu.',
      unavailable: 'Das Hook-Release ist gerade nicht verfügbar. Schau später noch mal vorbei.',
      failed: 'Prüf deine Verbindung und versuch’s noch mal.',
      copy: 'Hook-Snippet kopieren',
      pinned: 'Gepinnter SHA-256',
      footnotes: 'Fußnoten',
      footnote: 'Fußnote {{n}}',
      footnote1: 'Was das Skript genau macht, siehst du <anchor>hier</anchor>.',
      footnote1Hint: '(das Hook-Skript, öffnet in einem neuen Tab)',
      footnote1Loading: 'Was das Skript genau macht, siehst du hier.',
      footnote2: 'Gegen einen Hash gepinnt. So kann niemand ändern, was auf deinem Rechner läuft.',
    },
  },
};
