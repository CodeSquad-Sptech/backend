package br.com.code_squad.classes.service;

import br.com.code_squad.classes.dto.CursoImportadoDTO;

import br.com.code_squad.classes.model.importacao.Importacao;
import br.com.code_squad.classes.model.importacao.InfoCurso;
import br.com.code_squad.classes.model.importacao.matriculas.InfoMatriculas;
import br.com.code_squad.classes.model.importacao.concluintes.InfoConcluintes;
import br.com.code_squad.classes.model.importacao.matriculas.quantidades.*;
import br.com.code_squad.classes.model.importacao.concluintes.quantidades.*;

import br.com.code_squad.classes.repository.importacao.ImportacaoRepository;
import br.com.code_squad.classes.repository.importacao.InfoCursoRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.InfoMatriculaRepository;
import br.com.code_squad.classes.repository.importacao.concluintes.InfoConcluintesRepository;
import br.com.code_squad.classes.repository.importacao.matriculas.quantidades.*;
import br.com.code_squad.classes.repository.importacao.concluintes.quantidades.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ImportacaoService {

    private final ImportacaoRepository importacaoRepository;
    private final InfoCursoRepository infoCursoRepository;
    private final InfoMatriculaRepository infoMatriculaRepository;
    private final InfoConcluintesRepository infoConcluintesRepository;

    private final QuantidadeMatriculasIdadeRepository matriculasIdadeRepository;
    private final QuantidadeMatriculasRacaRepository matriculasRacaRepository;
    private final QuantidadeMatriculasSexoRepository matriculasSexoRepository;
    private final QuantidadeMatriculasTurnoRepository matriculasTurnoRepository;
    private final QuantidadeMatriculasOutrosRepository matriculasOutrosRepository;
    private final QuantidadeMatriculasRedeRepository matriculasRedeRepository;

    private final QuantidadeConcluintesIdadeRepository concluintesIdadeRepository;
    private final QuantidadeConcluintesOutrosRepository concluintesOutrosRepository;
    private final QuantidadeConcluintesRacaRepository concluintesRacaRepository;
    private final QuantidadeConcluintesSexoRepository concluintesSexoRepository;
    private final QuantidadeConcluintesTurnoRepository concluintesTurnoRepository;
    private final QuantidadeConcluintesRedeRepository concluintesRedeRepository;
    private final TransactionTemplate transactionTemplate;

    public ImportacaoService(
            ImportacaoRepository importacaoRepository,
            InfoCursoRepository infoCursoRepository,
            InfoMatriculaRepository infoMatriculaRepository,
            InfoConcluintesRepository infoConcluintesRepository,
            QuantidadeMatriculasIdadeRepository matriculasIdadeRepository,
            QuantidadeMatriculasRacaRepository matriculasRacaRepository,
            QuantidadeMatriculasSexoRepository matriculasSexoRepository,
            QuantidadeMatriculasTurnoRepository matriculasTurnoRepository,
            QuantidadeMatriculasOutrosRepository matriculasOutrosRepository,
            QuantidadeMatriculasRedeRepository matriculasRedeRepository,
            QuantidadeConcluintesIdadeRepository concluintesIdadeRepository,
            QuantidadeConcluintesOutrosRepository concluintesOutrosRepository,
            QuantidadeConcluintesRacaRepository concluintesRacaRepository,
            QuantidadeConcluintesSexoRepository concluintesSexoRepository,
            QuantidadeConcluintesTurnoRepository concluintesTurnoRepository,
            QuantidadeConcluintesRedeRepository concluintesRedeRepository,
            PlatformTransactionManager transactionManager) {

        this.importacaoRepository = importacaoRepository;
        this.infoCursoRepository = infoCursoRepository;
        this.infoMatriculaRepository = infoMatriculaRepository;
        this.infoConcluintesRepository = infoConcluintesRepository;

        this.matriculasIdadeRepository = matriculasIdadeRepository;
        this.matriculasRacaRepository = matriculasRacaRepository;
        this.matriculasSexoRepository = matriculasSexoRepository;
        this.matriculasTurnoRepository = matriculasTurnoRepository;
        this.matriculasOutrosRepository = matriculasOutrosRepository;
        this.matriculasRedeRepository = matriculasRedeRepository;

        this.concluintesIdadeRepository = concluintesIdadeRepository;
        this.concluintesOutrosRepository = concluintesOutrosRepository;
        this.concluintesRacaRepository = concluintesRacaRepository;
        this.concluintesSexoRepository = concluintesSexoRepository;
        this.concluintesTurnoRepository = concluintesTurnoRepository;
        this.concluintesRedeRepository = concluintesRedeRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ImportacaoResultado importar(
            Importacao importacao,
            List<CursoImportadoDTO> cursos) {

        if (importacao == null || cursos == null) {
            throw new IllegalArgumentException(
                    "A importação e a lista de cursos são obrigatórias."
            );
        }

        Integer idImportacao = transactionTemplate.execute(status -> executarImportacao(importacao, cursos));
        if (idImportacao == null) {
            throw new IllegalStateException("A transação não retornou o ID da importação.");
        }

        return new ImportacaoResultado(idImportacao, contarRegistros(cursos));
    }

    private Integer executarImportacao(Importacao importacao, List<CursoImportadoDTO> cursos) {
        for (CursoImportadoDTO cursoDTO : cursos) {
            if (cursoDTO == null || cursoDTO.getInfoCurso() == null) {
                throw new IllegalArgumentException("O DTO e os dados do curso são obrigatórios.");
            }
            importacao.adicionarCurso(cursoDTO.getInfoCurso());
        }

        Integer idImportacao;
        if (importacao.getIdImportacao() != null) {
            idImportacao = importacao.getIdImportacao();
        } else {
            idImportacao = importacaoRepository.inserir(importacao);
        }
        for (int i = 0; i < importacao.getCursos().size(); i++) {
            InfoCurso infoCurso = importacao.getCursos().get(i);
            CursoImportadoDTO cursoDTO = cursos.get(i);
            infoCurso.setFkImportacao(idImportacao);
            Integer idCurso = infoCursoRepository.inserir(infoCurso);
            salvarMatriculas(cursoDTO, idCurso);
            salvarConcluintes(cursoDTO, idCurso);
        }
        return idImportacao;
    }

    private Map<String, Integer> contarRegistros(List<CursoImportadoDTO> cursos) {
        Map<String, Integer> quantidades = new LinkedHashMap<>();
        quantidades.put("importacao", 1);
        quantidades.put("info_curso", cursos.size());
        quantidades.put("info_matriculas", cursos.size());
        quantidades.put("info_concluintes", cursos.size());

        for (CursoImportadoDTO curso : cursos) {
            contarSePresente(quantidades, "quantidade_matriculas_idade", curso.getQuantidadeMatriculasIdade());
            contarSePresente(quantidades, "quantidade_matriculas_raca", curso.getQuantidadeMatriculasRaca());
            contarSePresente(quantidades, "quantidade_matriculas_sexo", curso.getQuantidadeMatriculasSexo());
            contarSePresente(quantidades, "quantidade_matriculas_turno", curso.getQuantidadeMatriculasTurno());
            contarSePresente(quantidades, "quantidade_matriculas_outros", curso.getQuantidadeMatriculasOutros());
            contarSePresente(quantidades, "quantidade_matriculas_rede", curso.getQuantidadeMatriculasRede());
            contarSePresente(quantidades, "quantidade_concluintes_idade", curso.getQuantidadeConcluintesIdade());
            contarSePresente(quantidades, "quantidade_concluintes_outros", curso.getQuantidadeConcluintesOutros());
            contarSePresente(quantidades, "quantidade_concluintes_raca", curso.getQuantidadeConcluintesRaca());
            contarSePresente(quantidades, "quantidade_concluintes_sexo", curso.getQuantidadeConcluintesSexo());
            contarSePresente(quantidades, "quantidade_concluintes_turno", curso.getQuantidadeConcluintesTurno());
            contarSePresente(quantidades, "quantidade_concluintes_rede", curso.getQuantidadeConcluintesRede());
        }
        return quantidades;
    }

    private void contarSePresente(Map<String, Integer> quantidades, String tabela, Object entidade) {
        if (entidade != null) {
            quantidades.merge(tabela, 1, Integer::sum);
        }
    }

    private void salvarMatriculas(
            CursoImportadoDTO cursoDTO,
            Integer idCurso) {

        InfoMatriculas infoMatriculas =
                new InfoMatriculas(null, idCurso);

        Integer idInfoMatriculas =
                infoMatriculaRepository.inserir(infoMatriculas);

        QuantidadeMatriculasIdade idade =
                cursoDTO.getQuantidadeMatriculasIdade();

        if (idade != null) {
            idade.setFk(idInfoMatriculas);
            matriculasIdadeRepository.inserir(idade);
        }

        QuantidadeMatriculasRaca raca =
                cursoDTO.getQuantidadeMatriculasRaca();

        if (raca != null) {
            raca.setFk(idInfoMatriculas);
            matriculasRacaRepository.inserir(raca);
        }

        QuantidadeMatriculasSexo sexo =
                cursoDTO.getQuantidadeMatriculasSexo();

        if (sexo != null) {
            sexo.setFk(idInfoMatriculas);
            matriculasSexoRepository.inserir(sexo);
        }

        QuantidadeMatriculasTurno turno =
                cursoDTO.getQuantidadeMatriculasTurno();

        if (turno != null) {
            turno.setFk(idInfoMatriculas);
            matriculasTurnoRepository.inserir(turno);
        }

        QuantidadeMatriculasOutros outros =
                cursoDTO.getQuantidadeMatriculasOutros();

        if (outros != null) {
            outros.setFk(idInfoMatriculas);
            matriculasOutrosRepository.inserir(outros);
        }

        QuantidadeMatriculasRede rede =
                cursoDTO.getQuantidadeMatriculasRede();

        if (rede != null) {
            rede.setFk(idInfoMatriculas);
            matriculasRedeRepository.inserir(rede);
        }
    }

    private void salvarConcluintes(
            CursoImportadoDTO cursoDTO,
            Integer idCurso) {

        InfoConcluintes infoConcluintes =
                new InfoConcluintes(null, idCurso);

        Integer idInfoConcluintes =
                infoConcluintesRepository.inserir(infoConcluintes);

        QuantidadeConcluintesIdade idade =
                cursoDTO.getQuantidadeConcluintesIdade();

        if (idade != null) {
            idade.setFk(idInfoConcluintes);
            concluintesIdadeRepository.inserir(idade);
        }

        QuantidadeConcluintesOutros outros =
                cursoDTO.getQuantidadeConcluintesOutros();

        if (outros != null) {
            outros.setFk(idInfoConcluintes);
            concluintesOutrosRepository.inserir(outros);
        }

        QuantidadeConcluintesRaca raca =
                cursoDTO.getQuantidadeConcluintesRaca();

        if (raca != null) {
            raca.setFk(idInfoConcluintes);
            concluintesRacaRepository.inserir(raca);
        }

        QuantidadeConcluintesSexo sexo =
                cursoDTO.getQuantidadeConcluintesSexo();

        if (sexo != null) {
            sexo.setFk(idInfoConcluintes);
            concluintesSexoRepository.inserir(sexo);
        }

        QuantidadeConcluintesTurno turno =
                cursoDTO.getQuantidadeConcluintesTurno();

        if (turno != null) {
            turno.setFk(idInfoConcluintes);
            concluintesTurnoRepository.inserir(turno);
        }

        QuantidadeConcluintesRede rede =
                cursoDTO.getQuantidadeConcluintesRede();

        if (rede != null) {
            rede.setFk(idInfoConcluintes);
            concluintesRedeRepository.inserir(rede);
        }
    }
}
