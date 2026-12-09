package br.com.code_squad.classes.service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class DataHoraService {

    public String dataHoraAtual() {
        LocalDateTime agora = LocalDateTime.now();
        DateTimeFormatter formatador = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

        return agora.format(formatador);
    }

}
