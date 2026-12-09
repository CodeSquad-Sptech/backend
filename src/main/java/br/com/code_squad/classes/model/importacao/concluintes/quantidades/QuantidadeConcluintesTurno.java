package br.com.code_squad.classes.model.importacao.concluintes.quantidades;

import br.com.code_squad.classes.model.importacao.base.quantidades.Turno;

public class QuantidadeConcluintesTurno extends Turno {

    public QuantidadeConcluintesTurno(Integer id, Integer fk, Integer diurno, Integer noturno) {
        super(id, fk, diurno, noturno);
    }
}
