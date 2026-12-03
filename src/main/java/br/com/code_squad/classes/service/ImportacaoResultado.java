package br.com.code_squad.classes.service;

import java.util.Map;

public record ImportacaoResultado(Integer idImportacao, Map<String, Integer> quantidadePorTabela) {
    public ImportacaoResultado {
        quantidadePorTabela = Map.copyOf(quantidadePorTabela);
    }
}
