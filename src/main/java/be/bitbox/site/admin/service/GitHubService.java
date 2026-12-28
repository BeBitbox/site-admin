package be.bitbox.site.admin.service;

import be.bitbox.site.admin.config.GitHubConfig;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class GitHubService {

  private final GitHubConfig gitHubConfig;
  private final RestClient restClient;

  public GitHubService(GitHubConfig gitHubConfig) {
    this.gitHubConfig = gitHubConfig;
    restClient = RestClient.create();
  }

  public void triggerGitHubAction() {
    Map<String, Object> body = new HashMap<>();
    body.put("ref", "main"); // or your branch

    restClient.post()
        .uri(gitHubConfig.getWorkflowDispatchURL())
        .contentType(MediaType.APPLICATION_JSON)
        .headers(headers -> headers.setBearerAuth(gitHubConfig.githubToken()))
        .body(body)
        .retrieve()
        .toBodilessEntity();
  }

  public int logRunningWorkflowRuns() {
    Map response = restClient.get()
        .uri(gitHubConfig.getRunnersURL())
        .headers(headers -> headers.setBearerAuth(gitHubConfig.githubToken()))
        .retrieve()
        .body(Map.class);

    List<Map<String, Object>> runs = (List<Map<String, Object>>) response.get("workflow_runs");

    int counter = 0;
    for (Map<String, Object> run : runs) {
      String status = (String) run.get("status");
      if ("in_progress".equals(status) || "queued".equals(status)) {
        counter++;
      }
    }
    return counter;
  }
}
