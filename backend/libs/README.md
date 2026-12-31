# Mitgelieferte Bibliothek: Rulewright

[`maven-repo/`](maven-repo/) enthält Rulewright 0.5.0 (`rulewright-annotations`, `rulewright-starter`, `rulewright-test`).
Rulewright ist noch in keinem Maven-Repository veröffentlicht. Durch die Kopie laufen lokaler Build, CI und
Docker-Build ohne weitere Einrichtung. In das ausgelieferte Programm gelangt nur `rulewright-annotations`.

Neue Version übernehmen: in Rulewright `mvn clean install` ausführen, `.pom` und `.jar` der vier Artefakte
(`rulewright`, `-annotations`, `-starter`, `-test`) aus `~/.m2/repository/io/github/arnold1307/` hierher kopieren,
je Datei eine `.sha1`-Datei ergänzen und `rulewright.version` in der [`pom.xml`](../pom.xml) anpassen.
Sobald Rulewright veröffentlicht ist, entfallen dieser Ordner und der `<repository>`-Eintrag.
