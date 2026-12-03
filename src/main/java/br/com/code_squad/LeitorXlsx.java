package br.com.code_squad;

import br.com.code_squad.classes.dto.CursoImportadoDTO;
import br.com.code_squad.classes.model.importacao.InfoCurso;
import br.com.code_squad.classes.model.importacao.concluintes.quantidades.*;
import br.com.code_squad.classes.model.importacao.matriculas.quantidades.*;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class LeitorXlsx {

    private static final int[] COLUNAS_NUMERICAS = {
            0, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22,
            23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40,
            41, 42, 43, 44, 45, 46, 47, 48, 49, 50, 51, 52
    };

    public List<CursoImportadoDTO> extrairCursos(Path caminho) {
        return extrairCursos(caminho.toString());
    }

    public List<CursoImportadoDTO> extrairCursos(String nomeArquivo) {
        try (InputStream arquivo = new FileInputStream(nomeArquivo)) {
            return extrairCursos(arquivo, nomeArquivo);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public List<CursoImportadoDTO> extrairCursos(InputStream arquivo, String nome) {
        List<CursoImportadoDTO> cursosExtraidos = new ArrayList<>();

        try (Workbook workbook = new XSSFWorkbook(arquivo)) {
            DataFormatter formatter = new DataFormatter();

            Sheet sheet = workbook.getSheetAt(0);

            for (Row row : sheet) {
                if (row.getRowNum() == 0) {
                    continue;
                }

                validarDadosNumericos(row, formatter);
                CursoImportadoDTO curso = new CursoImportadoDTO();

                curso.setInfoCurso(new InfoCurso(
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(0))),
                        formatter.formatCellValue(row.getCell(1)),
                        formatter.formatCellValue(row.getCell(2)),
                        formatter.formatCellValue(row.getCell(3)),
                        formatter.formatCellValue(row.getCell(4)),
                        null
                ));

                curso.setQuantidadeMatriculasSexo(new QuantidadeMatriculasSexo(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(5))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(6)))
                ));

                curso.setQuantidadeMatriculasTurno(new QuantidadeMatriculasTurno(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(7))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(8)))
                ));

                curso.setQuantidadeMatriculasIdade(new QuantidadeMatriculasIdade(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(9))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(10))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(11))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(12))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(13))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(14))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(15))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(16)))
                ));

                curso.setQuantidadeMatriculasRaca(new QuantidadeMatriculasRaca(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(17))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(18))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(19))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(20))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(21))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(22)))
                ));

                curso.setQuantidadeMatriculasOutros(new QuantidadeMatriculasOutros(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(41))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(45))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(43))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(52))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(47)))
                ));

                curso.setQuantidadeMatriculasRede(new QuantidadeMatriculasRede(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(48))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(49)))
                ));

                curso.setQuantidadeConcluintesSexo(new QuantidadeConcluintesSexo(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(23))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(24)))
                ));

                curso.setQuantidadeConcluintesTurno(new QuantidadeConcluintesTurno(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(25))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(26)))
                ));

                curso.setQuantidadeConcluintesIdade(new QuantidadeConcluintesIdade(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(27))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(28))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(29))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(30))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(31))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(32))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(33))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(34)))
                ));

                curso.setQuantidadeConcluintesRaca(new QuantidadeConcluintesRaca(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(35))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(36))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(37))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(38))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(39))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(40)))
                ));

                curso.setQuantidadeConcluintesOutros(new QuantidadeConcluintesOutros(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(42))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(46))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(44)))
                ));

                curso.setQuantidadeConcluintesRede(new QuantidadeConcluintesRede(
                        null,
                        null,
                        Integer.parseInt(formatter.formatCellValue(row.getCell(50))),
                        Integer.parseInt(formatter.formatCellValue(row.getCell(51)))
                ));

                cursosExtraidos.add(curso);
            }

            return cursosExtraidos;

        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void validarDadosNumericos(Row row, DataFormatter formatter) {
        for (int coluna : COLUNAS_NUMERICAS) {
            try {
                Integer.parseInt(formatter.formatCellValue(row.getCell(coluna)));
            } catch (NumberFormatException e) {
                String enderecoCelula = CellReference.convertNumToColString(coluna) + (row.getRowNum() + 1);
                throw new IllegalArgumentException(
                        "Dado numérico inválido na célula " + enderecoCelula + "."
                );
            }
        }
    }
}
