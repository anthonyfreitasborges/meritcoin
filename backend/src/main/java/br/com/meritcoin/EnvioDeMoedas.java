package br.com.meritcoin;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;

@Service
class EnvioDeMoedas {
    private final UserRepository users;
    private final EnrollmentRepository enrollments;
    private final MovementRepository movements;
    private final MailService mail;

    EnvioDeMoedas(UserRepository users, EnrollmentRepository enrollments, MovementRepository movements, MailService mail) {
        this.users=users; this.enrollments=enrollments; this.movements=movements; this.mail=mail;
    }

    @Transactional
    Map<String,Object> enviar(Long professorId, Long alunoId, int quantidade, String mensagem) {
        UserAccount professor=users.findLockedById(professorId).orElseThrow(), aluno=users.findById(alunoId).orElseThrow();
        if(professor.role!=Role.PROFESSOR || aluno.role!=Role.ALUNO) throw new IllegalArgumentException("Perfis inválidos.");
        if(professor.curso==null || !enrollments.existsByAlunoIdAndCursoId(aluno.id, professor.curso.id)) throw new IllegalArgumentException("Aluno não está matriculado no curso lecionado pelo professor.");
        int saldo=Movement.saldo(movements.findByCarteiraIdOrderByDataDesc(professor.id), professor.id);
        if(saldo<quantidade) throw new IllegalArgumentException("Saldo insuficiente.");
        Movement debito=new Movement(); debito.carteira=professor; debito.origem=professor; debito.destino=aluno; debito.tipo=MovementType.ENVIO; debito.quantidade=quantidade; debito.motivo=mensagem;
        movements.save(debito);
        Movement credito=new Movement(); credito.carteira=aluno; credito.origem=professor; credito.destino=aluno; credito.tipo=MovementType.ENVIO; credito.quantidade=quantidade; credito.motivo=mensagem;
        movements.save(credito);
        mail.send(aluno.email,"Você recebeu moedas de reconhecimento","Olá "+aluno.nome+"! Você recebeu "+quantidade+" moedas de "+professor.nome+".\nMensagem: "+mensagem);
        return Map.of("mensagem","Moedas enviadas com sucesso.");
    }
}
