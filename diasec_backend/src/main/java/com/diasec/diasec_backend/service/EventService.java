package com.diasec.diasec_backend.service;

import java.time.LocalDate;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.diasec.diasec_backend.dao.EventMapper;
import com.diasec.diasec_backend.vo.EventVo;

@Service
public class EventService {
    
    @Autowired
    private EventMapper eventMapper;

    public List<EventVo> getEventsByStatus(String status) {
        List<EventVo> events = eventMapper.getEventsByStatus("all");
        LocalDate today = LocalDate.now();
        for (EventVo event : events) {
            if ("ongoing".equals(event.getStatus()) && isPeriodEnded(event.getPeriod(), today)) {
                event.setStatus("ended");
                eventMapper.updateEventStatus(event.getEventId(), "ended");
            }
        }
        if ("all".equals(status)) {
            return events;
        }
        return events.stream()
            .filter(event -> status.equals(event.getStatus()))
            .toList();
    }

    private boolean isPeriodEnded(String period, LocalDate today) {
        if (period == null || period.contains("당사") || !period.contains("~")) {
            return false;
        }
        String end = period.substring(period.indexOf('~') + 1).trim();
        try {
            return today.isAfter(LocalDate.parse(end));
        } catch (Exception e) {
            return false;
        }
    }

    public EventVo getEventById(int eventId) {
        return eventMapper.getEventById(eventId);
    }

    public void insertEvent(EventVo event) {
        Integer min = eventMapper.selectMinSortOrder();
        event.setSortOrder(min == null ? 1 : min - 1);
        eventMapper.insertEvent(event);
    }

    @Transactional
    public void updateEventOrder(List<EventVo> orders) {
        for (EventVo order : orders) {
            eventMapper.updateEventSortOrder(order.getEventId(), order.getSortOrder());
        }
    }
    
    public void updateEvent(EventVo event) {
        eventMapper.updateEvent(event);
    }

    public void deleteEvent(int eventId) {
        eventMapper.deleteEvent(eventId);
    }
}
    

