package io.lrsoftwares.context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Carrega um segredo diretamente da variável ou de um arquivo montado no container. */
final class SecretFiles {
    private SecretFiles() {}

    static String required(String name) {
        return required(name, System.getenv());
    }

    // Ambiente explícito permite testar a precedência sem alterar variáveis globais da JVM.
    static String required(String name, Map<String, String> environment) {
        String direct = environment.get(name);
        String file = environment.get(name + "_FILE");
        boolean hasDirect = direct != null && !direct.isBlank();
        boolean hasFile = file != null && !file.isBlank();
        if (hasDirect && hasFile) {
            throw new IllegalArgumentException("Set only " + name + " or " + name + "_FILE");
        }
        String value = direct;
        if (hasFile) {
            try {
                value = Files.readString(Path.of(file), StandardCharsets.UTF_8).strip();
            } catch (IOException | RuntimeException e) {
                // Não incluir conteúdo, caminho nem causa: erros devem ser seguros para logs.
                throw new IllegalArgumentException("Cannot read " + name + "_FILE");
            }
        }
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Set " + name + " or " + name + "_FILE");
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(name + " must be a single line");
        }
        return value;
    }
}
