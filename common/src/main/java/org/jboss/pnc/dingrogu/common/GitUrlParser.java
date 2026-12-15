package org.jboss.pnc.dingrogu.common;

import static java.util.regex.Pattern.compile;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkus.logging.Log;

/**
 * Parse a nice name from git repo URL.
 *
 * Git can use four major protocols to transfer data: Local, HTTP, Secure Shell (SSH) and Git.
 * https://git-scm.com/book/ch4-1.html
 *
 * @author Jakub Senko
 */
public class GitUrlParser {
    public static class GitUrlData {
        private String domain;
        private String organization;
        private String repository;

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }

        public String getOrganization() {
            return organization;
        }

        public void setOrganization(String organization) {
            this.organization = organization;
        }

        public String getRepository() {
            return repository;
        }

        public void setRepository(String repository) {
            this.repository = repository;
        }

        @Override
        public String toString() {
            return "GitUrlData{" + "domain='" + domain + '\'' + ", organization='" + organization + '\''
                    + ", repository='" + repository + '\'' + '}';
        }
    }

    private static final String PROTOCOL_HTTP_HTTPS = "(https?://)";

    private static final String PROTOCOL_GIT = "(git://)";

    private static final String PROTOCOL_GIT_SSH = "(git\\+ssh://)";

    private static final String PROTOCOL_SSH = "(ssh://)";

    private static final String PROTOCOLS = "(" + PROTOCOL_HTTP_HTTPS + "|" + PROTOCOL_GIT + "|" + PROTOCOL_GIT_SSH
            + "|" + PROTOCOL_SSH + ")";

    private static final String USER = "(?<user>[^@/ \\n]+?@)";

    private static final String DOMAIN = "(?<domain>(\\.?[0-9a-z\\-_\\~]+)+)";

    private static final String PORT = "(?<port>:[0-9]+)";

    private static final String PATH = ":?(?<path>/?([^:/\\s]+/)*[^:/\\s]+/?)";

    /**
     * git clone git://github.com/foo/foo.git git clone ssh://user@server/project.git git clone
     * git@github.com:foo/foo.git git clone https://foo.com/project.git
     */
    private static final Pattern REMOTE = compile(
            "^" + PROTOCOLS + "?" + USER + "?" + DOMAIN + PORT + "?" + PATH + "?$");

    public static GitUrlData parseToObject(String url) {

        Matcher matcher = REMOTE.matcher(url);
        if (!matcher.matches()) {
            return null;
        }
        String domain = matcher.group("domain");
        String path = matcher.group("path");

        if (domain == null || path == null) {
            return null;
        }

        GitUrlData gitData = new GitUrlData();
        gitData.setDomain(domain);

        // Normalize leading/trailing slashes so splitting does not yield empty segments
        String normalizedPath = path;
        if (normalizedPath.startsWith("/")) {
            normalizedPath = normalizedPath.substring(1);
        }
        if (normalizedPath.endsWith("/")) {
            normalizedPath = normalizedPath.substring(0, normalizedPath.length() - 1);
        }

        String[] pathParts = normalizedPath.split("/");
        int last = pathParts.length - 1;
        gitData.setRepository(
                pathParts[last].endsWith(".git") ? pathParts[last].substring(0, pathParts[last].length() - 4)
                        : pathParts[last]);

        // Everything before the repository is the organization (can contain nested subgroups,
        // e.g. GitLab 'group/subgroup/...'). This is joined back with '/'.
        int organizationEnd = last;

        // If the organization part right before the repository is 'gerrit', ignore it since that
        // git repository has no organization
        if (organizationEnd >= 1 && pathParts[organizationEnd - 1].equals("gerrit")) {
            organizationEnd = organizationEnd - 1;
        }

        if (organizationEnd >= 1) {
            gitData.setOrganization(String.join("/", Arrays.copyOfRange(pathParts, 0, organizationEnd)));
        }
        return gitData;
    }

    public static String generateInternalGitRepoName(String externalUrl) {
        GitUrlData urlData = GitUrlParser.parseToObject(externalUrl);
        if (urlData != null) {
            String organization = urlData.getOrganization();
            String repository = urlData.getRepository();
            if (organization != null && !organization.isEmpty()) {
                return organization + "/" + repository;
            } else {
                return repository;
            }
        } else if (externalUrl.contains("/")) {
            String[] a = externalUrl.split("/");
            if (a.length != 0) {
                return a[a.length - 1];
            } else {
                return null;
            }
        } else {
            return null;
        }
    }

    /**
     * Transforms the readwrite SCM url to the readonly one. It assumes we are using Gerrit with git+ssh protocol in url
     * or GitLab with SCP-like git url format.
     *
     * For Gerrit it replaces the protocol for "https" and adds "/gerrit" as the first path element.
     *
     * For GitLab it replaces the "git@" username with "https" protocol and replaces colon separating the hostname from
     * path with a slash.
     */
    public static String scmRepoURLReadOnly(String scmUrl) {

        if (scmUrl.startsWith("git@")) {
            // GitLab
            String result = scmUrl.replaceFirst("^git@", "https://");
            return result.replaceAll("(://[^:/]+):(.*)$", "$1/$2");
        } else {
            // Gerrit
            try {
                URI uri = new URI(scmUrl);
                if (uri.getHost() == null || uri.getPath() == null) {
                    return null;
                }
                return "https" + "://" + uri.getHost() + "/gerrit" + uri.getPath();

            } catch (URISyntaxException e) {
                Log.errorf("Cannot parse scm: '%s' to generate readonly repo", scmUrl, e);
                return null;
            }
        }
    }

}
