package de.papplic.ccr.discover;

import java.util.List;

public interface GitProviderService {

    record RemoteSkillFile(String path, String name) {}

    List<RemoteSkillFile> listSkillFiles(String fullName);

    String fetchFileContent(String fullName, String path);
}
