package de.progeek.kasper.repo

import de.progeek.kasper.security.CurrentUser
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/repos")
class RepoController(private val repoService: RepoService) {

    @GetMapping
    fun list(): List<RepoSummary> = repoService.list(CurrentUser.id())

    @GetMapping("/{id:[0-9]{1,18}}")
    fun detail(@PathVariable id: Long): RepoDetail = repoService.detail(CurrentUser.id(), id)

    @DeleteMapping("/{id:[0-9]{1,18}}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable id: Long) {
        repoService.deleteRepo(CurrentUser.id(), id)
    }

    @DeleteMapping("/{id:[0-9]{1,18}}/branches/{branchId:[0-9]{1,18}}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteBranch(@PathVariable id: Long, @PathVariable branchId: Long) {
        repoService.deleteBranch(CurrentUser.id(), id, branchId)
    }

    @GetMapping("/{id:[0-9]{1,18}}/branches/{branchId:[0-9]{1,18}}/technologies")
    fun technologies(@PathVariable id: Long, @PathVariable branchId: Long): TechnologyGraph =
        repoService.technologies(CurrentUser.id(), id, branchId)
}
