package com.clipforge.server.projects

import com.clipforge.server.db.ProjectsTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset

/**
 * Where projects are kept. Every method takes the owner's [userId], so there is no way to
 * read or change somebody else's project by accident.
 */
interface ProjectRepository {
    suspend fun listForUser(userId: String): List<Project>
    suspend fun find(userId: String, id: String): Project?
    suspend fun create(project: Project): Project

    /** Saves the changed fields. Returns false if the project doesn't exist for this user. */
    suspend fun update(project: Project): Boolean

    /** Returns false if the project doesn't exist for this user. */
    /** Remembers where the project's thumbnail is. Separate from [update], so it never undoes other changes. */
    suspend fun setThumbnail(userId: String, id: String, key: String): Boolean

    suspend fun delete(userId: String, id: String): Boolean
}

/** Stores projects in the `projects` table. */
class DatabaseProjectRepository(private val db: Database) : ProjectRepository {

    // SQL: SELECT * FROM projects WHERE user_id = ? ORDER BY updated_at DESC
    override suspend fun listForUser(userId: String): List<Project> = db.query {
        ProjectsTable.selectAll()
            .where { ProjectsTable.userId eq userId }
            .orderBy(ProjectsTable.updatedAt to SortOrder.DESC, ProjectsTable.id to SortOrder.ASC)
            .map { it.toProject() }
    }

    // SQL: SELECT * FROM projects WHERE user_id = ? AND id = ?
    override suspend fun find(userId: String, id: String): Project? = db.query {
        ProjectsTable.selectAll()
            .where { (ProjectsTable.userId eq userId) and (ProjectsTable.id eq id) }
            .map { it.toProject() }
            .singleOrNull()
    }

    // SQL: INSERT INTO projects (...) VALUES (...)
    override suspend fun create(project: Project): Project {
        db.query {
            ProjectsTable.insert {
                it[id] = project.id
                it[userId] = project.userId
                it[title] = project.title
                it[type] = project.type.dbValue
                it[status] = project.status.dbValue
                it[aspectRatio] = project.aspectRatio.dbValue
                it[durationSeconds] = project.durationSeconds
                it[sourceDurationSeconds] = project.sourceDurationSeconds
                it[createdAt] = project.createdAt.atOffset(ZoneOffset.UTC)
                it[updatedAt] = project.updatedAt.atOffset(ZoneOffset.UTC)
                it[thumbnailKey] = project.thumbnailKey
                it[folder] = project.folder
                it[currentJobId] = project.currentJobId
                it[publishTitle] = project.publishTitle
                it[publishDescription] = project.publishDescription
                it[publishTags] = project.publishTags
            }
        }
        return project
    }

    // SQL: UPDATE projects SET title = ?, status = ?, ... WHERE user_id = ? AND id = ?
    override suspend fun update(project: Project): Boolean = db.query {
        ProjectsTable.update({ (ProjectsTable.userId eq project.userId) and (ProjectsTable.id eq project.id) }) {
            it[title] = project.title
            it[status] = project.status.dbValue
            it[durationSeconds] = project.durationSeconds
            it[updatedAt] = project.updatedAt.atOffset(ZoneOffset.UTC)
            it[aspectRatio] = project.aspectRatio.dbValue
            it[type] = project.type.dbValue
            it[folder] = project.folder
            it[currentJobId] = project.currentJobId
            it[publishTitle] = project.publishTitle
            it[publishDescription] = project.publishDescription
            it[publishTags] = project.publishTags
        } == 1
    }

    // SQL: UPDATE projects SET thumbnail_key = ? WHERE user_id = ? AND id = ?
    override suspend fun setThumbnail(userId: String, id: String, key: String): Boolean = db.query {
        ProjectsTable.update({ (ProjectsTable.userId eq userId) and (ProjectsTable.id eq id) }) {
            it[thumbnailKey] = key
        } == 1
    }

    // SQL: DELETE FROM projects WHERE user_id = ? AND id = ?
    override suspend fun delete(userId: String, id: String): Boolean = db.query {
        ProjectsTable.deleteWhere { (ProjectsTable.userId eq userId) and (ProjectsTable.id eq id) } == 1
    }

    /** One row → our [Project] model. Text from the database is turned back into enums. */
    private fun ResultRow.toProject() = Project(
        id = this[ProjectsTable.id],
        userId = this[ProjectsTable.userId],
        title = this[ProjectsTable.title],
        type = ProjectType.entries.first { it.dbValue == this[ProjectsTable.type] },
        status = ProjectStatus.entries.first { it.dbValue == this[ProjectsTable.status] },
        aspectRatio = AspectRatio.entries.first { it.dbValue == this[ProjectsTable.aspectRatio] },
        durationSeconds = this[ProjectsTable.durationSeconds],
        sourceDurationSeconds = this[ProjectsTable.sourceDurationSeconds],
        createdAt = this[ProjectsTable.createdAt].toInstant(),
        updatedAt = this[ProjectsTable.updatedAt].toInstant(),
        thumbnailKey = this[ProjectsTable.thumbnailKey],
        folder = this[ProjectsTable.folder],
        currentJobId = this[ProjectsTable.currentJobId],
        publishTitle = this[ProjectsTable.publishTitle],
        publishDescription = this[ProjectsTable.publishDescription],
        publishTags = this[ProjectsTable.publishTags],
    )
}
