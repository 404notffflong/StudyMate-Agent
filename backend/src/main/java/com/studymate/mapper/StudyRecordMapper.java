package com.studymate.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.domain.StudyRecord;
import org.apache.ibatis.annotations.Mapper;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

@Mapper
public interface StudyRecordMapper extends BaseMapper<StudyRecord> {
    default List<StudyRecord> todayPomodoroRecords(Collection<Long> userIds) {
        if (userIds.isEmpty()) return List.of();
        return selectList(Wrappers.<StudyRecord>lambdaQuery()
                .select(StudyRecord::getUserId, StudyRecord::getDurationMinutes)
                .in(StudyRecord::getUserId, userIds)
                .eq(StudyRecord::getStudyDate, LocalDate.now())
                .eq(StudyRecord::getNotes, "番茄钟专注")
                .ge(StudyRecord::getDurationMinutes, 1));
    }
}
