package br.com.code_squad;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class StatusLogger {

    private static final Logger LOGGER = LogManager.getLogger(StatusLogger.class);
    private static final Pattern ID_STATUS_VALIDO = Pattern.compile("[A-Za-z0-9._-]+");

    private final Path statusDir;

    public StatusLogger() {
        String diretorioConfigurado = System.getenv("STATUS_DIR");
        this.statusDir = Path.of(
                diretorioConfigurado == null || diretorioConfigurado.isBlank()
                        ? "/dados/status"
                        : diretorioConfigurado
        );
        try {
            Files.createDirectories(statusDir);
        } catch (IOException e) {
            LOGGER.error("[ERRO] Não foi possível criar o diretório de status {}: {}",
                    statusDir, e.getClass().getSimpleName());
        }
    }

    public void registrar(String idStatus, String etapa, String status, String detalhe) {
        if (!idValido(idStatus)) {
            return;
        }

        String detalheSanitizado = detalhar(detalhe);
        String linha = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
                + "|" + etapa + "|" + status + "|" + detalheSanitizado;

        try {
            Files.writeString(
                    statusDir.resolve(idStatus + ".log"),
                    linha + "\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException e) {
            LOGGER.error("[ERRO] Não foi possível registrar o status {} no arquivo {}.log: {}",
                    etapa, idStatus, e.getClass().getSimpleName());
        }
    }

    public int contarErros(String idStatus, String etapa) {
        if (!idValido(idStatus)) {
            return 0;
        }

        Path arquivo = statusDir.resolve(idStatus + ".log");
        if (!Files.exists(arquivo)) {
            return 0;
        }

        try {
            int erros = 0;
            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                String[] campos = linha.split("\\|", -1);
                if (campos.length >= 4 && campos[1].equals(etapa) && campos[2].equals("ERRO")) {
                    erros++;
                }
            }
            return erros;
        } catch (IOException e) {
            LOGGER.error("[ERRO] Não foi possível contar erros no arquivo {}.log: {}",
                    idStatus, e.getClass().getSimpleName());
            return 0;
        }
    }

    public boolean etapaConcluida(String idStatus, String etapa) {
        if (!idValido(idStatus)) {
            return false;
        }

        Path arquivo = statusDir.resolve(idStatus + ".log");
        if (!Files.exists(arquivo)) {
            return false;
        }

        try {
            boolean concluida = false;

            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                String[] campos = linha.split("\\|", -1);

                if (campos.length >= 4 && campos[1].equals(etapa)) {
                    concluida = campos[2].equals("OK");
                }
            }

            return concluida;
        } catch (IOException e) {
            LOGGER.error("[ERRO] Não foi possível verificar a etapa {} no arquivo {}.log: {}",
                    etapa, idStatus, e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean idValido(String idStatus) {
        return idStatus != null && ID_STATUS_VALIDO.matcher(idStatus).matches();
    }

    private String detalhar(String detalhe) {
        if (detalhe == null) {
            return "";
        }
        String sanitizado = detalhe
                .replace("|", " ")
                .replace("\r", " ")
                .replace("\n", " ");
        return sanitizado.length() <= 150
                ? sanitizado
                : sanitizado.substring(0, 150);
    }

    public Integer obterIdImportacao(String idStatus) {
        if (!idValido(idStatus)) {
            return null;
        }

        Path arquivo = statusDir.resolve(idStatus + ".log");
        if (!Files.exists(arquivo)) {
            return null;
        }

        try {
            Integer id = null;

            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                String[] campos = linha.split("\\|", -1);

                if (campos.length >= 4
                        && campos[1].equals("ID_IMPORTACAO")
                        && campos[2].equals("OK")) {
                    id = Integer.parseInt(campos[3]);
                }
            }

            return id;
        } catch (IOException | NumberFormatException e) {
            LOGGER.error("[ERRO] Não foi possível recuperar o ID da importação {}.", idStatus);
            return null;
        }
    }
}