package com.javalens.ui.common.text;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The language of a text, by the name of its file. Decides which lexer colours it. */
public enum Language {
    PLAIN, JAVA, BYTECODE, XML, HTML, JSP, PROPERTIES, MANIFEST, JSON, YAML, INI, SQL, CSS, JAVASCRIPT, GROOVY, KOTLIN,
    SCALA, SHELL, BATCH, POWERSHELL, PYTHON, MARKDOWN, PROTO, DTD, DOCKERFILE;

    private static final Map<String, Language> BY_EXTENSION = new HashMap<>();

    static {
        put(XML, "xml", "xsd", "wsdl", "tld", "xhtml", "fxml", "xsl", "xslt", "xmi", "jrxml", "wsdd", "svg", "jnlp", "pom",
                "classpath", "project");
        put(JSP, "jsp", "jspf", "tag", "jspx", "tagx");
        put(HTML, "html", "htm", "vm", "ftl", "mustache");
        put(PROPERTIES, "properties", "list", "factories", "imports", "policy");
        put(MANIFEST, "mf", "sf");
        put(JSON, "json");
        put(YAML, "yml", "yaml");
        put(INI, "ini", "conf", "cfg", "toml");
        put(SQL, "sql", "ddl", "pls", "pks", "pkb");
        put(CSS, "css", "less", "scss");
        put(JAVASCRIPT, "js", "mjs", "ts", "jsx", "tsx");
        put(JAVA, "java");
        put(GROOVY, "groovy", "gradle");
        put(KOTLIN, "kt", "kts");
        put(SCALA, "scala");
        put(SHELL, "sh", "bash");
        put(BATCH, "bat", "cmd");
        put(POWERSHELL, "ps1");
        put(PYTHON, "py");
        put(MARKDOWN, "md");
        put(PROTO, "proto");
        put(DTD, "dtd");
    }

    private static void put(Language l, String... extensions) {
        List.of(extensions).forEach(e -> BY_EXTENSION.put(e, l));
    }

    /** @param path name or path of a file */
    public static Language of(String path) {
        String n = path.toLowerCase(Locale.ROOT);
        String name = n.substring(n.lastIndexOf('/') + 1);
        if (name.equals("dockerfile")) {
            return DOCKERFILE;
        }
        if (n.contains("meta-inf/services/")) {
            return PROPERTIES; // class names and # comments
        }
        return BY_EXTENSION.getOrDefault(name.substring(name.lastIndexOf('.') + 1), PLAIN);
    }
}
