import type { Translations } from '../types';

export const landing: Translations['landing'] = {
  header: {
    home: 'Kasper Startseite',
    sections: 'Seitenabschnitte',
    how: 'Ablauf',
    sent: 'Daten',
    watched: 'Überwachung',
    setup: 'Einrichtung',
    login: 'Anmelden',
    register: 'Konto erstellen',
  },
  trust: {
    metadata: 'Nur Metadaten, nie Quellcode',
    pinned: 'Hook per SHA-256 gepinnt',
    email: 'Warnungen per E-Mail',
  },
  hero: {
    eyebrow: 'Ein Pre-Push-Hook, der weiter aufpasst',
    line1: 'Einmal pushen.',
    line2: 'Gewarnt werden,',
    highlight: 'für immer.',
    lead: 'Ein Git-Pre-Push-Hook schickt Kasper die Dependencies deiner npm-, Go-, Python- und Maven-Projekte. Wird eine davon verwundbar oder erreicht ihr End of Life, bekommst du eine E-Mail, auch wenn du nie wieder pushst.',
    cta: 'Konto erstellen',
    seeHook: 'Zum Hook',
  },
  how: {
    eyebrow: 'So funktioniert’s',
    title: 'Ein Hook beim Push. Eine Lampe, die an bleibt.',
    lead: 'Du richtest es einmal ein. Danach merkt sich Kasper alles für dich.',
    steps: {
      push: {
        when: 'Bei git push',
        title: 'Der Hook läuft',
        body: 'Git ruft den Pre-Push-Hook auf. Er lädt das Kasper-Skript herunter und führt es nur aus, wenn sein SHA-256 zum gepinnten Hash passt.',
      },
      map: {
        when: 'Auf deinem Rechner',
        title: 'Dein Stack wird erfasst',
        body: 'Das Skript liest die Dependency-Dateien im gepushten Commit und baut daraus einen Graphen deiner Pakete. Der Code bleibt lokal.',
      },
      file: {
        when: 'Gespeichert',
        title: 'Kasper behält die Liste',
        body: 'Die Technologieliste jedes Branches wird gespeichert und mit neuen Sicherheitshinweisen und End-of-Life-Terminen abgeglichen.',
      },
      later: {
        when: 'Monate später',
        title: 'Du erfährst davon',
        body: 'Ein neuer Sicherheitshinweis oder ein End-of-Life-Termin landet in deinem Postfach, auch wenn seitdem niemand gepusht hat.',
      },
    },
  },
  privacy: {
    eyebrow: 'Was gesendet wird',
    title: 'Kasper liest deine Dependency-Liste, nicht deinen Code.',
    local: {
      title: 'Das Skript läuft auf deinem Rechner',
      body: 'Es liest die Dependency-Dateien im Commit, den du pushst ({{files}}), und sendet nur, was darin steht: Paketnamen und Versionen, die Go-Version und welche Pakete voneinander abhängen. Dein Quellcode verlässt den Rechner nie.',
    },
    pinned: {
      title: 'Gepinnt per SHA-256-Hash',
      body: 'Ändert sich jemals, was wir ausliefern, bricht dein Push ab, statt etwas auszuführen, das du nicht freigegeben hast.',
    },
    caption: 'Beispiel dafür, was ein Push sendet (gekürzt)',
    exampleLabel: 'Beispiel für die Daten, die ein Push sendet',
  },
  watched: {
    eyebrow: 'Was überwacht wird',
    title: 'Worauf dein Build steht',
    lead: 'Kasper speichert die Technologieliste jedes Branches und gleicht sie mit neuen Sicherheitshinweisen und End-of-Life-Terminen ab. Aktuell liest der Hook npm-, Go-, Python- und Maven-Projekte, weitere Projekttypen folgen. Du entscheidest, wie oft du davon hörst: bei jedem Push, nur bei Befunden, als tägliche Zusammenfassung oder gar nicht.',
    packages: {
      label: 'Pakete',
      note: 'Der komplette Baum aus {{npmLock}}: Die Dependency, die du nie ausgewählt hast, ist meist die mit dem Sicherheitshinweis. Dazu die Module in {{goMod}}, gepinnte Pakete in {{requirements}} und direkte Dependencies in {{pom}}.',
    },
    runtime: {
      label: 'Go-Version',
      example: '{{directive}} in {{file}}',
      note: 'End-of-Life-Termine sind so wichtig wie Sicherheitshinweise: Danach gibt es keine Sicherheitsupdates mehr.',
    },
    findingsTitle: 'Befunde, klar benannt',
    findingsBody: 'Sicherheitshinweise tragen ihren Schweregrad. End of Life hat ein eigenes Label, denn da geht es um Zeit, nicht um Schweregrad.',
  },
  cta: {
    title: 'Richte es heute ein. Hör von Kasper, wenn es darauf ankommt.',
    lead: 'Fünf Minuten pro Repository. Keine CI-Änderungen, keine App zu installieren.',
    button: 'Konto erstellen',
  },
  footer: {
    login: 'Anmelden',
    register: 'Konto erstellen',
    setup: 'Einrichtung',
    copyright: '© {{year}} Progeek',
  },
  watchLog: {
    label: 'Beispiel: Was Kasper dir im Lauf der Zeit zu einem Repository schickt',
    caption: 'Überwachungsprotokoll',
    alertPrefix: 'Warn-E-Mail:',
    footer: 'Darstellung für ein Beispiel-Repository, keine echten Daten.',
    day: 'Tag {{day}}',
    push: { detail: 'Hook besteht die Hash-Prüfung und sendet die Dependency-Liste' },
    report: { title: 'Bericht in deinem Postfach', detail: '2 Sicherheitshinweise, nichts mit End of Life' },
    quiet: { title: 'Seitdem keine Pushes', detail: 'Deine Technologieliste bleibt gespeichert und wird weiter geprüft' },
    eol: { title: '{{name}} hat sein End of Life erreicht', detail: 'Direkte Dependency in {{file}}' },
    advisory: { title: 'Neuer Sicherheitshinweis: {{name}}', detail: 'Transitiv, über ein Paket, das du nie ausgewählt hast' },
  },
  setup: {
    eyebrow: 'Einrichtung',
    title: 'Fünf Minuten, einmal pro Repository',
    lead: 'Keine CI-Änderungen, keine App zu installieren. Git führt den Hook vor jedem Push aus. Er braucht nur bash, git, curl und die üblichen Unix-Tools und läuft deshalb unter Linux, macOS und Git Bash unter Windows.',
    stepPrefix: 'Schritt {{n}}:',
    steps: {
      account: {
        title: 'Konto erstellen',
        body: '<anchor>Registriere dich</anchor> und öffne den Bestätigungslink, den wir dir per E-Mail schicken.',
      },
      token: {
        title: 'Token erstellen',
        body: 'Erstelle unter <strong>Einstellungen → API-Tokens</strong> einen Token pro Rechner. Er wird nur einmal angezeigt, kopier ihn also sofort.',
      },
      git: {
        title: 'Git den Token geben',
        body: 'Führe <cmd>{{command}}</cmd> aus',
      },
      email: {
        title: 'Commit-E-Mail prüfen',
        body: '<cmd>{{command}}</cmd> muss eine bestätigte Adresse in deinem Konto sein. Weitere Adressen fügst du in den Einstellungen hinzu.',
      },
      hook: {
        title: 'Hook installieren',
        body: 'Füge das Snippet in <cmd>{{file}}</cmd> ein (beginne eine neue Datei mit <cmd>{{shebang}}</cmd> und führe dann <cmd>{{chmod}}</cmd> aus)',
      },
    },
    snippet: {
      unavailableTitle: 'Das Hook-Snippet ist gerade nicht verfügbar',
      failedTitle: 'Das Hook-Snippet konnte nicht geladen werden',
      devUnavailable: 'In dieser Entwicklungsumgebung gibt es noch keinen veröffentlichten Hook. Führe <cmd>{{command}}</cmd> aus und lade die Seite dann neu.',
      unavailable: 'Das Hook-Release ist gerade nicht verfügbar. Schau bitte später noch einmal vorbei.',
      failed: 'Prüf deine Verbindung und versuch es noch einmal.',
      copy: 'Hook-Snippet kopieren',
      pinned: 'Gepinnter SHA-256',
      footnotes: 'Fußnoten',
      footnote: 'Fußnote {{n}}',
      footnote1: 'Sieh dir <anchor>hier</anchor> genau an, was das Skript macht.',
      footnote1Hint: '(das Hook-Skript, öffnet in einem neuen Tab)',
      footnote1Loading: 'Sieh dir hier genau an, was das Skript macht.',
      footnote2: 'Gegen einen Hash gepinnt, damit niemand ändern kann, was auf deinem Rechner läuft.',
    },
  },
};
