package br.com.meritcoin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api")
class ApiController {
    private final InstitutionRepository institutions;
    private final CourseRepository courses;
    private final UserRepository users;
    private final EnrollmentRepository enrollments;
    private final SemesterRepository semesters;
    private final AdvantageRepository advantages;
    private final MovementRepository movements;
    private final RedemptionRepository redemptions;
    private final MailService mail;
    private final AuthService auth;
    private final BenefitPolicies policies;
    private final BusinessOperationRepository operations;
    @Value("${app.admin.email}") String adminEmail;
    @Value("${app.admin.password}") String adminPassword;

    ApiController(InstitutionRepository i, CourseRepository c, UserRepository u, EnrollmentRepository e,
                  SemesterRepository s, AdvantageRepository a, MovementRepository m, RedemptionRepository r, MailService mail, AuthService auth, BenefitPolicies policies, BusinessOperationRepository operations) {
        this.institutions=i; this.courses=c; this.users=u; this.enrollments=e; this.semesters=s;
        this.advantages=a; this.movements=m; this.redemptions=r; this.mail=mail; this.auth=auth; this.policies=policies; this.operations=operations;
    }

    record LoginRequest(@Email @NotBlank String email, @NotBlank String senha) {}
    record RegisterRequest(@NotBlank String nome,@Email @NotBlank String email,String cpf,String rg,String endereco,
                           String cnpj,Role role,Long instituicaoId,Long cursoId,List<Long> cursoIds,@NotBlank String senha) {}
    record TransferRequest(@NotNull Long professorId,@NotNull Long alunoId,@NotNull @Min(1) Integer quantidade,@NotBlank String mensagem) {}
    record AdvantageRequest(@NotBlank @Size(max=255) String nome,@NotBlank @Size(max=2000) String descricao,@Size(max=255) String fotoUrl,@NotNull @Min(1) Integer custoMoedas,@NotNull Long empresaId, BenefitConfig politica) {}
    record SemesterRequest(@NotBlank String descricao) {}
    record EnrollRequest(@NotNull Long alunoId,@NotNull Long cursoId) {}
    record ProfileRequest(@NotBlank String nome,@Email @NotBlank String email,String endereco,String senha) {}

    @PostMapping("/auth/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest req) {
        if(req.email().equals(adminEmail) && Objects.equals(req.senha(),adminPassword))
            return ResponseEntity.ok(Map.of("id",0,"nome","Administrador","email",adminEmail,"role","ADMIN","token",auth.issue(null)));
        Optional<UserAccount> found=users.findByEmail(req.email()).filter(u -> u.ativo && auth.matches(req.senha(),u.senhaHash));
        return found.<ResponseEntity<?>>map(u -> { Map<String,Object> dto=userDto(u); dto.put("token",auth.issue(u)); return ResponseEntity.ok(dto); })
            .orElseGet(() -> ResponseEntity.status(401).body(Map.of("erro","Credenciais inválidas.")));
    }

    @PostMapping("/auth/logout") void logout(HttpServletRequest request) { auth.logout(request); }

    @PostMapping("/usuarios")
    @Transactional
    Map<String,Object> register(@Valid @RequestBody RegisterRequest r) {
        if(r.senha().length()<8) throw new IllegalArgumentException("A senha precisa ter ao menos 8 caracteres.");
        if(users.findByEmail(r.email()).isPresent()) throw new IllegalArgumentException("E-mail já cadastrado.");
        if(r.role()==Role.ADMIN) throw new IllegalArgumentException("Administrador não pode ser cadastrado por esta rota.");
        if(r.role()==null) throw new IllegalArgumentException("Informe o perfil do usuário.");
        if((r.role()==Role.ALUNO || r.role()==Role.PROFESSOR) && (r.cpf()==null || r.cpf().isBlank() || r.instituicaoId()==null)) throw new IllegalArgumentException("Aluno e professor precisam de CPF e instituição.");
        if(r.role()==Role.PROFESSOR && r.cursoId()==null) throw new IllegalArgumentException("Professor precisa informar o curso em que leciona.");
        if(r.role()==Role.ALUNO && (r.cursoIds()==null || r.cursoIds().isEmpty()) && r.cursoId()==null) throw new IllegalArgumentException("Aluno precisa selecionar ao menos um curso.");
        if(r.role()==Role.ALUNO && (r.rg()==null || r.rg().isBlank() || r.endereco()==null || r.endereco().isBlank())) throw new IllegalArgumentException("Aluno precisa informar RG e endereço.");
        if(r.role()==Role.EMPRESA && (r.cnpj()==null || r.cnpj().isBlank())) throw new IllegalArgumentException("Empresa precisa informar CNPJ.");
        if(r.role()==Role.EMPRESA && (r.instituicaoId()!=null || r.cursoId()!=null)) throw new IllegalArgumentException("Empresa não deve informar instituição ou curso.");
        if(r.role()!=Role.EMPRESA && (r.cnpj()!=null || r.cpf()==null || r.cpf().isBlank())) throw new IllegalArgumentException("Informe somente o CPF para este perfil.");
        if(r.cpf()!=null && users.existsByCpf(r.cpf())) throw new IllegalArgumentException("CPF já cadastrado.");
        if(r.cnpj()!=null && users.existsByCnpj(r.cnpj())) throw new IllegalArgumentException("CNPJ já cadastrado.");
        UserAccount u=new UserAccount(); u.nome=r.nome(); u.email=r.email(); u.role=r.role(); u.senhaHash=auth.hash(r.senha());
        u.cpf=r.cpf(); u.rg=r.rg(); u.endereco=r.endereco(); u.cnpj=r.cnpj();
        if(r.instituicaoId()!=null) u.instituicao=institutions.findById(r.instituicaoId()).orElseThrow();
        List<Long> courseIds = r.role()==Role.ALUNO && r.cursoIds()!=null && !r.cursoIds().isEmpty()
            ? r.cursoIds().stream().distinct().toList()
            : r.cursoId()==null ? List.of() : List.of(r.cursoId());
        List<Course> selectedCourses=new ArrayList<>();
        for(Long courseId:courseIds) {
            Course course=courses.findById(courseId).orElseThrow();
            if(u.instituicao==null || !course.instituicao.id.equals(u.instituicao.id)) throw new IllegalArgumentException("Todos os cursos devem pertencer à instituição selecionada.");
            selectedCourses.add(course);
        }
        if(r.role()==Role.PROFESSOR && !selectedCourses.isEmpty()) u.curso=selectedCourses.get(0);
        u=users.save(u);
        if(u.role==Role.ALUNO) for(Course course:selectedCourses) { Enrollment enrollment=new Enrollment(); enrollment.aluno=u; enrollment.curso=course; enrollments.save(enrollment); }
        Map<String,Object> dto=userDto(u); dto.put("token",auth.issue(u)); return dto;
    }
    @GetMapping("/instituicoes") List<Map<String,Object>> institutions(){ return institutions.findAll().stream().map(i->Map.<String,Object>of("id",i.id,"nome",i.nome,"codigo",i.codigo)).toList(); }
    @PostMapping("/instituicoes") Map<String,Object> addInstitution(@RequestBody Map<String,String> b,HttpServletRequest request){
        auth.require(request,Role.ADMIN);
        if(b.get("nome")==null || b.get("nome").isBlank() || b.get("codigo")==null || b.get("codigo").isBlank()) throw new IllegalArgumentException("Informe nome e código da instituição.");
        Institution i=institutions.save(new Institution(b.get("nome"),b.get("codigo"))); return Map.of("id",i.id,"nome",i.nome,"codigo",i.codigo);
    }
    @GetMapping("/cursos") List<Map<String,Object>> courses(@RequestParam(required=false) Long instituicaoId){ return (instituicaoId==null?courses.findAll():courses.findByInstituicaoId(instituicaoId)).stream().map(c->Map.<String,Object>of("id",c.id,"nome",c.nome,"instituicaoId",c.instituicao.id,"instituicao",c.instituicao.nome)).toList(); }
    @PostMapping("/cursos") Map<String,Object> addCourse(@RequestBody Map<String,Object> b,HttpServletRequest request){
        auth.require(request,Role.ADMIN);
        if(b.get("nome")==null || b.get("instituicaoId")==null) throw new IllegalArgumentException("Informe nome e instituição do curso.");
        Course c=new Course(); c.nome=b.get("nome").toString(); c.instituicao=institutions.findById(Long.valueOf(b.get("instituicaoId").toString())).orElseThrow(); c=courses.save(c); return Map.of("id",c.id,"nome",c.nome,"instituicaoId",c.instituicao.id,"instituicao",c.instituicao.nome);
    }

    @PutMapping("/instituicoes/{id}") Map<String,Object> updateInstitution(@PathVariable Long id,@RequestBody Map<String,String> b,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        Institution i=institutions.findById(id).orElseThrow();
        if(b.get("nome")==null || b.get("nome").isBlank() || b.get("codigo")==null || b.get("codigo").isBlank()) throw new IllegalArgumentException("Informe nome e código.");
        i.nome=b.get("nome").trim(); i.codigo=b.get("codigo").trim(); institutions.save(i);
        return Map.of("id",i.id,"nome",i.nome,"codigo",i.codigo);
    }
    @DeleteMapping("/instituicoes/{id}") void deleteInstitution(@PathVariable Long id,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        if(!courses.findByInstituicaoId(id).isEmpty()) throw new IllegalArgumentException("Remova os cursos da instituição primeiro.");
        if(users.findAll().stream().anyMatch(u->u.instituicao!=null && u.instituicao.id.equals(id))) throw new IllegalArgumentException("Instituição possui usuários vinculados.");
        institutions.deleteById(id);
    }
    @PutMapping("/cursos/{id}") Map<String,Object> updateCourse(@PathVariable Long id,@RequestBody Map<String,Object> b,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        Course c=courses.findById(id).orElseThrow();
        if(b.get("nome")==null || b.get("nome").toString().isBlank() || b.get("instituicaoId")==null) throw new IllegalArgumentException("Informe nome e instituição.");
        Institution institution=institutions.findById(Long.valueOf(b.get("instituicaoId").toString())).orElseThrow();
        if(!c.instituicao.id.equals(institution.id) && (!enrollments.findByCursoId(id).isEmpty() || users.findAll().stream().anyMatch(u->u.curso!=null && u.curso.id.equals(id)))) throw new IllegalArgumentException("Curso vinculado a usuários não pode mudar de instituição.");
        c.nome=b.get("nome").toString().trim(); c.instituicao=institution; courses.save(c);
        return Map.of("id",c.id,"nome",c.nome,"instituicaoId",institution.id,"instituicao",institution.nome);
    }
    @DeleteMapping("/cursos/{id}") void deleteCourse(@PathVariable Long id,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        if(!enrollments.findByCursoId(id).isEmpty() || users.findAll().stream().anyMatch(u->u.curso!=null && u.curso.id.equals(id))) throw new IllegalArgumentException("Curso possui usuários vinculados.");
        courses.deleteById(id);
    }

    @GetMapping("/professores/{id}/alunos") List<Map<String,Object>> students(@PathVariable Long id,HttpServletRequest request) {
        auth.requireSelf(request,id);
        UserAccount p=users.findById(id).orElseThrow(); if(p.role!=Role.PROFESSOR || p.curso==null) throw new IllegalArgumentException("Professor sem curso vinculado.");
        return enrollments.findByCursoId(p.curso.id).stream().map(e->userDto(e.aluno)).toList();
    }

    @PostMapping("/matriculas")
    @Transactional
    Map<String,Object> enroll(@Valid @RequestBody EnrollRequest r,HttpServletRequest request) {
        auth.requireSelf(request,r.alunoId());
        UserAccount a=users.findById(r.alunoId()).orElseThrow(); Course c=courses.findById(r.cursoId()).orElseThrow();
        if(a.role!=Role.ALUNO) throw new IllegalArgumentException("O usuário informado não é aluno.");
        if(!a.instituicao.id.equals(c.instituicao.id)) throw new IllegalArgumentException("Aluno e curso devem pertencer à mesma instituição.");
        if(enrollments.existsByAlunoIdAndCursoId(a.id,c.id)) throw new IllegalArgumentException("Aluno já matriculado.");
        Enrollment e=new Enrollment(); e.aluno=a; e.curso=c; e=enrollments.save(e);
        return Map.of("id",e.id,"alunoId",a.id,"aluno",a.nome,"cursoId",c.id,"curso",c.nome);
    }

    @DeleteMapping("/matriculas/{id}") void removeEnrollment(@PathVariable Long id,HttpServletRequest request) {
        Enrollment e=enrollments.findById(id).orElseThrow(); auth.requireSelf(request,e.aluno.id); enrollments.delete(e);
    }

    @GetMapping("/usuarios/{id}") Map<String,Object> user(@PathVariable Long id,HttpServletRequest request){ auth.requireSelf(request,id); return userDto(users.findById(id).orElseThrow()); }
    @PutMapping("/usuarios/{id}") Map<String,Object> updateUser(@PathVariable Long id,@Valid @RequestBody ProfileRequest r,HttpServletRequest request) {
        auth.requireSelf(request,id);
        UserAccount u=users.findById(id).orElseThrow();
        if(users.findByEmail(r.email()).filter(other->!other.id.equals(id)).isPresent()) throw new IllegalArgumentException("E-mail já cadastrado.");
        u.nome=r.nome().trim(); u.email=r.email().trim();
        if(u.role==Role.ALUNO) u.endereco=r.endereco();
        if(r.senha()!=null && !r.senha().isBlank()) {
            if(r.senha().length()<8) throw new IllegalArgumentException("A senha precisa ter ao menos 8 caracteres.");
            u.senhaHash=auth.hash(r.senha());
        }
        users.save(u); return userDto(u);
    }
    @DeleteMapping("/usuarios/{id}") @Transactional void deactivateUser(@PathVariable Long id,HttpServletRequest request) {
        auth.requireSelf(request,id);
        UserAccount u=users.findById(id).orElseThrow(); u.ativo=false; users.save(u); auth.logout(request);
    }
    @GetMapping("/usuarios/{id}/matriculas") List<Map<String,Object>> studentEnrollments(@PathVariable Long id,HttpServletRequest request){
        auth.requireSelf(request,id);
        UserAccount student=users.findById(id).orElseThrow();
        if(student.role!=Role.ALUNO) throw new IllegalArgumentException("Somente alunos possuem matrículas.");
        return enrollments.findByAlunoId(student.id).stream().map(e->Map.<String,Object>of(
            "id",e.id,"cursoId",e.curso.id,"curso",e.curso.nome,"instituicao",e.curso.instituicao.nome)).toList();
    }
    @GetMapping("/usuarios/{id}/saldo") Map<String,Object> balance(@PathVariable Long id,HttpServletRequest request){
        auth.requireSelf(request,id);
        int saldo=movements.findByCarteiraIdOrderByDataDesc(id).stream().mapToInt(m -> signed(m,id)).sum();
        return Map.of("saldo",saldo);
    }
    @GetMapping("/usuarios/{id}/extrato") List<Map<String,Object>> statement(@PathVariable Long id,HttpServletRequest request){
        auth.requireSelf(request,id);
        return movements.findByCarteiraIdOrderByDataDesc(id).stream().map(m -> Map.<String,Object>of(
            "id",m.id,"tipo",m.tipo,"quantidade",signed(m,id),"data",m.data,"motivo",m.motivo==null?"":m.motivo,
            "origem",m.origem==null?"Sistema":m.origem.nome,"destino",m.destino==null?"":m.destino.nome)).toList();
    }
    private int signed(Movement m,Long walletId) {
        if(m.tipo==MovementType.CREDITO_SEMESTRE) return m.quantidade;
        if(m.tipo==MovementType.ENVIO || m.tipo==MovementType.ESTORNO_ENVIO) {
            int sign=m.destino!=null && m.destino.id.equals(walletId)?1:-1;
            return m.tipo==MovementType.ESTORNO_ENVIO?-sign*m.quantidade:sign*m.quantidade;
        }
        if(m.tipo==MovementType.ESTORNO_RESGATE) return m.quantidade;
        return -m.quantidade;
    }

    @PostMapping("/professores/enviar") @Transactional
    Map<String,Object> transfer(@Valid @RequestBody TransferRequest r,HttpServletRequest request) {
        auth.require(request,Role.PROFESSOR); auth.requireSelf(request,r.professorId());
        BusinessOperation operation=new BusinessOperation(); operation.tipo=OperationType.ENVIO;
        operation.solicitante=users.findById(r.professorId()).orElseThrow(); operation.origem=operation.solicitante;
        operation.destino=users.findById(r.alunoId()).orElseThrow(); operation.quantidade=r.quantidade(); operation.mensagem=r.mensagem();
        operations.save(operation); execute(operation);
        return Map.of("mensagem","Moedas enviadas com sucesso.","operacaoId",operation.id);
    }
    @PostMapping("/vantagens")
    Map<String,Object> createAdvantage(@Valid @RequestBody AdvantageRequest r,HttpServletRequest request) {
        auth.require(request,Role.EMPRESA); auth.requireSelf(request,r.empresaId());
        UserAccount empresa=users.findById(r.empresaId()).orElseThrow();
        if(empresa.role!=Role.EMPRESA) throw new IllegalArgumentException("Somente empresas podem cadastrar vantagens.");
        Advantage a=new Advantage(); a.nome=r.nome(); a.descricao=r.descricao(); a.fotoUrl=r.fotoUrl(); a.custoMoedas=r.custoMoedas(); a.empresa=empresa; a.politica=policies.normalize(r.politica(),r.custoMoedas()); a=advantages.save(a); return advantageDto(a,null);
    }
    @PutMapping("/vantagens/{id}") Map<String,Object> updateAdvantage(@PathVariable Long id,@Valid @RequestBody AdvantageRequest r,HttpServletRequest request) {
        auth.require(request,Role.EMPRESA);
        Advantage a=advantages.findById(id).orElseThrow(); auth.requireSelf(request,a.empresa.id);
        a.nome=r.nome(); a.descricao=r.descricao(); a.fotoUrl=r.fotoUrl(); a.custoMoedas=r.custoMoedas(); a.politica=policies.normalize(r.politica()==null?a.politica:r.politica(),r.custoMoedas()); advantages.save(a);
        return advantageDto(a,null);
    }
    @DeleteMapping("/vantagens/{id}") void deactivateAdvantage(@PathVariable Long id,HttpServletRequest request) {
        auth.require(request,Role.EMPRESA);
        Advantage a=advantages.findById(id).orElseThrow(); auth.requireSelf(request,a.empresa.id);
        a.ativa=false; advantages.save(a);
    }
    @GetMapping("/vantagens") List<Map<String,Object>> listAdvantages(@RequestParam(required=false) Long alunoId,HttpServletRequest request){
        Long received=null;
        if(alunoId!=null) {
            auth.require(request,Role.ALUNO); auth.requireSelf(request,alunoId);
            received=receivedCoins(alunoId);
        }
        final Long total=received;
        return advantages.findByAtivaTrue().stream().map(a->advantageDto(a,total)).toList();
    }
    private long receivedCoins(Long studentId) {
        return movements.findByCarteiraIdOrderByDataDesc(studentId).stream()
            .filter(m->m.tipo==MovementType.ENVIO && m.destino!=null && m.destino.id.equals(studentId))
            .mapToLong(m->m.quantidade).sum() - movements.findByCarteiraIdOrderByDataDesc(studentId).stream()
            .filter(m->m.tipo==MovementType.ESTORNO_ENVIO && m.destino!=null && m.destino.id.equals(studentId))
            .mapToLong(m->m.quantidade).sum();
    }
    private Map<String,Object> advantageDto(Advantage a,Long received) {
        Map<String,Object> dto=new LinkedHashMap<>();
        dto.put("id",a.id); dto.put("nome",a.nome); dto.put("descricao",a.descricao);
        dto.put("fotoUrl",a.fotoUrl==null?"":a.fotoUrl); dto.put("custoMoedas",a.custoMoedas);
        dto.put("empresa",a.empresa.nome); dto.put("empresaId",a.empresa.id);
        dto.put("politica",a.politica==null?BenefitConfig.standard():a.politica);
        if(received!=null) dto.put("calculo",policies.calculate(a,received));
        return dto;
    }
    @PostMapping("/resgates/{vantagemId}") @Transactional
    Map<String,Object> redeem(@PathVariable Long vantagemId,@RequestParam Long alunoId,@RequestParam(required=false) Integer custoEsperado,HttpServletRequest request) {
        auth.require(request,Role.ALUNO); auth.requireSelf(request,alunoId);
        BusinessOperation operation=new BusinessOperation(); operation.tipo=OperationType.RESGATE;
        operation.solicitante=users.findById(alunoId).orElseThrow(); operation.origem=operation.solicitante;
        operation.vantagem=advantages.findById(vantagemId).orElseThrow(); operation.quantidade=custoEsperado;
        operations.save(operation);
        return execute(operation);
    }
    @GetMapping("/resgates/aluno/{id}") List<Map<String,Object>> redemptions(@PathVariable Long id,HttpServletRequest request){ auth.requireSelf(request,id); return redemptions.findByAlunoIdOrderByDataDesc(id).stream().map(r->Map.<String,Object>of("id",r.id,"codigo",r.codigo,"vantagem",r.vantagem.nome,"custo",r.custo,"data",r.data,"status",r.status,"custoOriginal",r.custoOriginal==null?r.custo:r.custoOriginal,"descontoMoedas",r.descontoMoedas==null?0:r.descontoMoedas,"regraAplicada",r.regraAplicada==null?"Custo padrão, sem desconto.":r.regraAplicada)).toList(); }
    @PostMapping("/resgates/{codigo}/utilizar") @Transactional
    Map<String,Object> useCoupon(@PathVariable String codigo,HttpServletRequest request) {
        auth.require(request,Role.EMPRESA);
        Redemption coupon=redemptions.findLockedByCodigo(codigo).orElseThrow(()->new IllegalArgumentException("Cupom não encontrado."));
        auth.requireSelf(request,coupon.vantagem.empresa.id);
        if(coupon.status!=RedemptionStatus.GERADO) throw new IllegalArgumentException("Cupom já utilizado ou cancelado.");
        coupon.status=RedemptionStatus.UTILIZADO; redemptions.save(coupon);
        return Map.of("codigo",coupon.codigo,"status",coupon.status,"mensagem","Cupom utilizado com sucesso.");
    }

    record OperationRequest(@NotNull OperationType tipo, Long professorId, Long alunoId, Long vantagemId,
                            @Min(1) Integer quantidade, String mensagem) {}
    @PostMapping("/operacoes") @Transactional
    Map<String,Object> createOperation(@Valid @RequestBody OperationRequest r,HttpServletRequest request) {
        if(r.tipo()!=OperationType.ENVIO && r.tipo()!=OperationType.RESGATE) throw new IllegalArgumentException("Tipo de operação inválido.");
        BusinessOperation o=new BusinessOperation(); o.tipo=r.tipo();
        if(o.tipo==OperationType.ENVIO) {
            auth.require(request,Role.PROFESSOR); auth.requireSelf(request,r.professorId());
            if(r.alunoId()==null || r.quantidade()==null || r.mensagem()==null || r.mensagem().isBlank()) throw new IllegalArgumentException("Informe aluno, quantidade e mensagem.");
            o.solicitante=users.findById(r.professorId()).orElseThrow(); o.origem=o.solicitante;
            o.destino=users.findById(r.alunoId()).orElseThrow(); o.quantidade=r.quantidade(); o.mensagem=r.mensagem();
        } else {
            auth.require(request,Role.ALUNO); auth.requireSelf(request,r.alunoId());
            if(r.vantagemId()==null) throw new IllegalArgumentException("Informe a vantagem.");
            o.solicitante=users.findById(r.alunoId()).orElseThrow(); o.origem=o.solicitante;
            o.vantagem=advantages.findById(r.vantagemId()).orElseThrow();
        }
        operations.save(o); return operationDto(o);
    }
    @PostMapping("/operacoes/{id}/executar") @Transactional
    Map<String,Object> executeOperation(@PathVariable Long id,HttpServletRequest request) {
        BusinessOperation o=operations.findLockedById(id).orElseThrow();
        auth.requireSelf(request,o.solicitante.id);
        return execute(o);
    }
    @PostMapping("/operacoes/{id}/cancelar") @Transactional
    Map<String,Object> cancelOperation(@PathVariable Long id,HttpServletRequest request) {
        BusinessOperation o=operations.findLockedById(id).orElseThrow(); auth.requireSelf(request,o.solicitante.id);
        if(o.status!=OperationStatus.PENDENTE) throw new IllegalArgumentException("Somente operações pendentes podem ser canceladas.");
        o.status=OperationStatus.CANCELADA; o.canceladaEm=java.time.LocalDateTime.now(); operations.save(o);
        return operationDto(o);
    }
    @PostMapping("/admin/operacoes/{id}/estornar") @Transactional
    Map<String,Object> reverseOperation(@PathVariable Long id,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        BusinessOperation original=operations.findLockedById(id).orElseThrow();
        if(original.status!=OperationStatus.EFETIVADA || original.estorno!=null ||
           original.tipo!=OperationType.ENVIO && original.tipo!=OperationType.RESGATE)
            throw new IllegalArgumentException("Esta operação não pode ser estornada.");
        BusinessOperation reversal=new BusinessOperation(); reversal.tipo=original.tipo==OperationType.ENVIO?OperationType.ESTORNO_ENVIO:OperationType.ESTORNO_RESGATE;
        reversal.operacaoOriginal=original; reversal.origem=original.origem; reversal.destino=original.destino;
        reversal.vantagem=original.vantagem; reversal.resgate=original.resgate; reversal.quantidade=original.quantidade;
        operations.save(reversal);
        if(reversal.tipo==OperationType.ESTORNO_ENVIO) {
            UserAccount student=users.findLockedById(original.destino.id).orElseThrow();
            if(walletBalance(student.id)<original.quantidade) throw new IllegalArgumentException("O aluno não possui saldo suficiente para estornar o envio.");
            addMovement(original.origem,original.origem,original.destino,MovementType.ESTORNO_ENVIO,original.quantidade,"Estorno da operação #"+id,null,reversal);
            addMovement(student,original.origem,original.destino,MovementType.ESTORNO_ENVIO,original.quantidade,"Estorno da operação #"+id,null,reversal);
        } else {
            if(original.resgate==null || original.resgate.status!=RedemptionStatus.GERADO) throw new IllegalArgumentException("Somente cupons ainda não utilizados podem ser estornados.");
            original.resgate.status=RedemptionStatus.CANCELADO; redemptions.save(original.resgate);
            UserAccount student=users.findLockedById(original.origem.id).orElseThrow();
            addMovement(student,student,null,MovementType.ESTORNO_RESGATE,original.quantidade,"Estorno da operação #"+id,original.resgate,reversal);
        }
        reversal.status=OperationStatus.EFETIVADA; reversal.efetivadaEm=java.time.LocalDateTime.now();
        operations.save(reversal); original.estorno=reversal; operations.save(original);
        return operationDto(reversal);
    }
    @GetMapping("/operacoes") List<Map<String,Object>> listOperations(HttpServletRequest request) {
        UserAccount actor=(UserAccount)request.getAttribute("account");
        if(actor==null && !Boolean.TRUE.equals(request.getAttribute("admin"))) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED);
        return (actor==null?operations.findAllByOrderByCriadaEmDesc():operations.findBySolicitanteIdOrderByCriadaEmDesc(actor.id))
            .stream().map(this::operationDto).toList();
    }
    private Map<String,Object> operationDto(BusinessOperation o) {
        Map<String,Object> dto=new LinkedHashMap<>(); dto.put("id",o.id); dto.put("tipo",o.tipo); dto.put("status",o.status);
        dto.put("solicitante",o.solicitante==null?"Administrador":o.solicitante.nome);
        dto.put("origem",o.origem==null?"":o.origem.nome); dto.put("destino",o.destino==null?"":o.destino.nome);
        dto.put("vantagem",o.vantagem==null?"":o.vantagem.nome); dto.put("quantidade",o.quantidade);
        dto.put("mensagem",o.mensagem==null?"":o.mensagem); dto.put("criadaEm",o.criadaEm);
        dto.put("efetivadaEm",o.efetivadaEm); dto.put("canceladaEm",o.canceladaEm);
        dto.put("operacaoOriginalId",o.operacaoOriginal==null?null:o.operacaoOriginal.id);
        dto.put("estornoId",o.estorno==null?null:o.estorno.id);
        return dto;
    }
    private int walletBalance(Long id) { return movements.findByCarteiraIdOrderByDataDesc(id).stream().mapToInt(m->signed(m,id)).sum(); }
    private void addMovement(UserAccount wallet,UserAccount origin,UserAccount destination,MovementType type,int amount,String reason,Redemption redemption,BusinessOperation operation) {
        Movement m=new Movement(); m.carteira=wallet; m.origem=origin; m.destino=destination; m.tipo=type;
        m.quantidade=amount; m.motivo=reason; m.resgate=redemption; m.operacao=operation; movements.save(m);
    }
    @FunctionalInterface private interface OperationCommand { Map<String,Object> execute(BusinessOperation operation); }
    private Map<String,Object> execute(BusinessOperation o) {
        if(o.status!=OperationStatus.PENDENTE) throw new IllegalArgumentException("Somente operações pendentes podem ser executadas.");
        Map<OperationType,OperationCommand> commands=Map.of(OperationType.ENVIO,this::executeTransfer,OperationType.RESGATE,this::executeRedemption);
        OperationCommand command=commands.get(o.tipo);
        if(command==null) throw new IllegalArgumentException("Tipo de operação inválido.");
        return command.execute(o);
    }
    private Map<String,Object> executeTransfer(BusinessOperation o) {
            UserAccount teacher=users.findLockedById(o.origem.id).orElseThrow(), student=users.findById(o.destino.id).orElseThrow();
            if(!teacher.ativo || !student.ativo || teacher.role!=Role.PROFESSOR || student.role!=Role.ALUNO || o.quantidade==null || o.quantidade<1)
                throw new IllegalArgumentException("Envio indisponível.");
            if(teacher.curso==null || !enrollments.existsByAlunoIdAndCursoId(student.id,teacher.curso.id)) throw new IllegalArgumentException("Aluno não está matriculado no curso lecionado pelo professor.");
            if(walletBalance(teacher.id)<o.quantidade) throw new IllegalArgumentException("Saldo insuficiente.");
            addMovement(teacher,teacher,student,MovementType.ENVIO,o.quantidade,o.mensagem,null,o);
            addMovement(student,teacher,student,MovementType.ENVIO,o.quantidade,o.mensagem,null,o);
            o.status=OperationStatus.EFETIVADA; o.efetivadaEm=java.time.LocalDateTime.now(); operations.save(o);
            mail.send(student.email,"Você recebeu moedas de reconhecimento","Olá "+student.nome+"! Você recebeu "+o.quantidade+" moedas de "+teacher.nome+".\nMensagem: "+o.mensagem);
            return operationDto(o);
    }
    private Map<String,Object> executeRedemption(BusinessOperation o) {
            UserAccount student=users.findLockedById(o.origem.id).orElseThrow(); Advantage v=advantages.findById(o.vantagem.id).orElseThrow();
            if(!student.ativo || student.role!=Role.ALUNO || !v.ativa) throw new IllegalArgumentException("Resgate indisponível.");
            BenefitQuote quote=policies.calculate(v,receivedCoins(student.id));
            if(o.quantidade!=null && !o.quantidade.equals(quote.custoFinal())) throw new IllegalArgumentException("O valor do benefício mudou. Confira o novo custo e confirme novamente.");
            if(!quote.elegivel()) throw new IllegalArgumentException(quote.regra());
            if(walletBalance(student.id)<quote.custoFinal()) throw new IllegalArgumentException("Saldo insuficiente.");
            Redemption r=new Redemption(); r.aluno=student; r.vantagem=v; r.custo=quote.custoFinal(); r.custoOriginal=quote.custoOriginal();
            r.descontoMoedas=quote.descontoMoedas(); r.regraAplicada=quote.regra(); r.politicaAplicada=v.politica==null?BenefitConfig.standard():v.politica;
            redemptions.save(r); o.resgate=r; o.quantidade=r.custo;
            addMovement(student,student,null,MovementType.RESGATE,r.custo,"Resgate: "+v.nome+" — "+quote.regra(),r,o);
            o.status=OperationStatus.EFETIVADA; o.efetivadaEm=java.time.LocalDateTime.now(); operations.save(o);
            mail.send(v.empresa.email,"Novo resgate de vantagem","A vantagem "+v.nome+" foi resgatada por "+r.custo+" MC. "+r.regraAplicada+" Código para conferência: "+r.codigo);
            mail.send(student.email,"Seu cupom MeritCoin","Vantagem: "+v.nome+"\nCódigo: "+r.codigo+"\nCusto: "+r.custo+" MC. "+r.regraAplicada+"\nApresente este código presencialmente.");
            return Map.of("codigo",r.codigo,"vantagem",v.nome,"custo",r.custo,"calculo",quote,"operacaoId",o.id,"mensagem","Resgate realizado. O cupom foi enviado por e-mail.");
    }
    @PostMapping("/admin/semestres/iniciar")
    @Transactional
    Map<String,Object> startSemester(@Valid @RequestBody SemesterRequest r,HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        String description=r.descricao().trim();
        semesters.findFirstByAtivoTrue().ifPresent(active -> { throw new IllegalArgumentException(
            "O semestre "+active.descricao+" já está ativo desde "+active.inicio+". Encerre-o antes de iniciar outro."); });
        if(semesters.existsByDescricaoIgnoreCase(description)) throw new IllegalArgumentException("O semestre "+description+" já foi registrado. Escolha outro ano ou período.");
        Semester s=new Semester(); s.descricao=description; s.inicio=java.time.LocalDateTime.now(); s.ativo=true; semesters.save(s);
        for(UserAccount p:users.findByRole(Role.PROFESSOR)) {
            Movement m=new Movement(); m.carteira=p; m.tipo=MovementType.CREDITO_SEMESTRE; m.quantidade=1000; m.motivo="Crédito inicial do semestre "+s.descricao; m.semestre=s; movements.save(m);
        }
        return Map.of("mensagem","Semestre "+s.descricao+" iniciado. "+users.findByRole(Role.PROFESSOR).size()+" professor(es) receberam 1.000 MC.","semestre",s.descricao);
    }
    @PostMapping("/admin/semestres/finalizar")
    @Transactional
    Map<String,String> finishSemester(HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        Semester s=semesters.findFirstByAtivoTrue().orElseThrow(()->new IllegalArgumentException("Não há semestre ativo."));
        s.ativo=false; s.fim=java.time.LocalDateTime.now(); semesters.save(s);
        return Map.of("mensagem","Semestre finalizado.");
    }
    @GetMapping("/admin/semestres") List<Map<String,Object>> allSemesters(HttpServletRequest request){ auth.require(request,Role.ADMIN); return semesters.findAll().stream().map(s->Map.<String,Object>of("id",s.id,"descricao",s.descricao,"inicio",s.inicio==null?"":s.inicio,"fim",s.fim==null?"":s.fim,"ativo",s.ativo,"professoresCreditados",movements.countBySemestreIdAndTipo(s.id,MovementType.CREDITO_SEMESTRE))).toList(); }
    @GetMapping("/admin/professores/quantidade") Map<String,Object> teacherCount(HttpServletRequest request) {
        auth.require(request,Role.ADMIN);
        return Map.of("quantidade",users.findByRole(Role.PROFESSOR).size());
    }

    private Map<String,Object> userDto(UserAccount u) {
        Map<String,Object> d=new LinkedHashMap<>(); d.put("id",u.id); d.put("nome",u.nome); d.put("email",u.email); d.put("role",u.role);
        d.put("instituicao",u.instituicao==null?"":u.instituicao.nome); d.put("instituicaoId",u.instituicao==null?null:u.instituicao.id);
        d.put("curso",u.curso==null?"":u.curso.nome); d.put("cursoId",u.curso==null?null:u.curso.id); d.put("endereco",u.endereco==null?"":u.endereco);
        List<String> studentCourses=u.role==Role.ALUNO?enrollments.findByAlunoId(u.id).stream().map(e->e.curso.nome).distinct().toList():List.of();
        if(studentCourses.isEmpty() && u.role==Role.ALUNO && u.curso!=null) studentCourses=List.of(u.curso.nome);
        d.put("cursos",studentCourses); return d;
    }
    @ExceptionHandler({IllegalArgumentException.class,NoSuchElementException.class})
    ResponseEntity<?> badRequest(Exception e){ return ResponseEntity.badRequest().body(Map.of("erro",e.getMessage()==null?"Dados inválidos.":e.getMessage())); }
    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<?> serviceUnavailable(Exception e){ return ResponseEntity.status(503).body(Map.of("erro",e.getMessage()==null?"Serviço temporariamente indisponível.":e.getMessage())); }
}
