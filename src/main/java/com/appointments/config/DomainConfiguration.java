package com.appointments.config;

import com.appointments.repository.AppointmentRepository;
import com.appointments.repository.AvailabilitySlotRepository;
import com.appointments.repository.ProfessionalRepository;
import com.appointments.repository.memory.InMemoryAppointmentRepository;
import com.appointments.service.AvailabilityService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Declare the domain collaborators that Spring must create and manage.
@Configuration(proxyBeanMethods = false)
public class DomainConfiguration {

    @Bean
    public Clock clock() {
        // Supply the real clock used to validate future availability.
        return Clock.systemUTC();
    }

    @Bean
    public AppointmentRepository appointmentRepository() {
        // Keep appointments in memory until their SQLite repository is implemented.
        return new InMemoryAppointmentRepository();
    }

    @Bean
    public AvailabilityService availabilityService(
            ProfessionalRepository professionalRepository,
            AvailabilitySlotRepository slotRepository,
            AppointmentRepository appointmentRepository,
            Clock clock) {

        // Connect the existing service to the objects managed by Spring.
        return new AvailabilityService(
                professionalRepository,
                slotRepository,
                appointmentRepository,
                clock);
    }
}