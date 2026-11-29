from .room_scene_api import RoomPhotoSceneView
from .species_recognition import SpeciesRecognitionView
from .living_api import DaylightView, FieldEvidenceView, ProjectedComparisonView, RegionView, RegionSuggestionView, ReviewView, RoomView, VisitRegistrationView
from django.urls import path
from .visit_photographs import VisitPhotoView
from .commerce_storefront_api import CommerceCatalogView, CommerceCatalogPhotoView, CommerceCartView
from .commerce_public_catalog_api import PublicCommerceCatalogView, PublicCommerceCoverView
from .commerce_business_real_api import BusinessInquiriesView, BusinessAcceptQuoteView
from .commerce_orders_api import CommerceOrdersView, CommerceOrderDetailView, CommerceOrderAcceptQuoteView, CommerceOrderCancelView, CommerceOrderTransferClaimView, CommerceOrderReturnView
from .commerce_orders_api import CommerceDeliveryPriceView, CommerceDirectOrderView
from .assistant import PlantAssistantView
from .care_calendar_api import PlantCareCalendarHistoryView
from .commerce_api import QACommerceRequestsView, QACommerceRequestView, QACommerceCatalogView, QACommerceRequestActionView, QACommerceRFQsView, QACommerceRFQAcceptView
from .botanical.api import BotanicalMediaView, BotanicalTaxonomyView
from .species_library import BotanicalSpeciesLibraryView, BotanicalSpeciesLibraryDetailView
from .demo_api import (DemoAccessView, InspectionPlansView, InspectionActionView, InspectionPhotoView, ServiceRequestsView,
                       ServiceRequestView, CatalogView, CatalogImageView, CartView, DemoOrdersView, DemoOrderView)
from .views import HandoverClaimView, HandoverPreviewView
from .views import PlantCareGuideView
from .views import PlantEventSubmissionsView, PlantQuestionSubmissionsView
from .views import SpaceDetailView, PlantDetailView, PlantRelocationView, PlantCoverPhotoView, PlantEventsView, PlantFollowUpDateView, PlantNicknameView, PlantsView, SpacesView, PlantQuestionsView, PlantQuestionResolveView, PlantCircleView

from .website_inbox import receive_website_enquiry

urlpatterns = [
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/photos/", VisitPhotoView.as_view(), name="plantupia-visit-photos"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/photos/<int:photo_id>/", VisitPhotoView.as_view(), name="plantupia-visit-photo"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/regions/", RegionView.as_view(), name="plantupia-trace-region"),
    path("plants/<uuid:plant_id>/compare-regions/", ProjectedComparisonView.as_view(), name="plantupia-compare-regions"),
    path("plants/<uuid:plant_id>/align-visits/", VisitRegistrationView.as_view(), name="plantupia-align-visits"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/suggest-region/", RegionSuggestionView.as_view(), name="plantupia-suggest-region"),
    path("spaces/<uuid:space_id>/room/daylight/", DaylightView.as_view(), name="plantupia-daylight"),
    path("spaces/<uuid:space_id>/room/<int:number>/scene/", RoomPhotoSceneView.as_view(),
         name="plantupia-room-photo-scene"),
    path("spaces/<uuid:space_id>/room/", RoomView.as_view(), name="plantupia-room"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/", FieldEvidenceView.as_view(), name="plantupia-field-evidence"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/reviews/", ReviewView.as_view(), name="plantupia-evidence-review"),
    path("website/enquiries/", receive_website_enquiry, name="plantupia-website-enquiries"),
    # The sole future customer Shop data source; no QA models or active checkout.
    # Curated anonymous web showcase. Never exposes private carts, prices in draft or checkout.
    path("commerce/public/catalog/", PublicCommerceCatalogView.as_view(), name="plantupia-public-commerce-catalog"),
    path("commerce/public/products/<uuid:product_id>/cover/", PublicCommerceCoverView.as_view(), name="plantupia-public-commerce-cover"),
    path("commerce/catalog/", CommerceCatalogView.as_view(), name="plantupia-real-commerce-catalog"),
    path("commerce/catalog/<uuid:product_id>/image/", CommerceCatalogPhotoView.as_view(), name="plantupia-real-commerce-image"),
    path("commerce/cart/", CommerceCartView.as_view(), name="plantupia-real-commerce-cart"),
    path("commerce/business/inquiries/", BusinessInquiriesView.as_view(), name="plantupia-real-business-inquiries"),
    path("commerce/business/inquiries/<uuid:inquiry_id>/accept/", BusinessAcceptQuoteView.as_view(), name="plantupia-real-business-accept"),
    path("commerce/delivery-price/", CommerceDeliveryPriceView.as_view(), name="plantupia-real-commerce-delivery-price"),
    path("commerce/orders/direct/", CommerceDirectOrderView.as_view(), name="plantupia-real-commerce-direct-order"),
    path("commerce/orders/", CommerceOrdersView.as_view(), name="plantupia-real-commerce-orders"),
    path("commerce/orders/<uuid:order_id>/", CommerceOrderDetailView.as_view(), name="plantupia-real-commerce-order"),
    path("commerce/orders/<uuid:order_id>/accept-quote/", CommerceOrderAcceptQuoteView.as_view(), name="plantupia-real-commerce-accept-quote"),
    path("commerce/orders/<uuid:order_id>/cancel/", CommerceOrderCancelView.as_view(), name="plantupia-real-commerce-cancel"),
    path("commerce/orders/<uuid:order_id>/transfer-reference/", CommerceOrderTransferClaimView.as_view(), name="plantupia-real-commerce-transfer-reference"),
    path("commerce/orders/<uuid:order_id>/return/", CommerceOrderReturnView.as_view(), name="plantupia-real-commerce-return"),
    path("care-calendar/history/", PlantCareCalendarHistoryView.as_view(), name="plantupia-care-calendar-history"),
    path("library/identify/", SpeciesRecognitionView.as_view(), name="plantupia-photo-identification"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/evidence/identify/",
         SpeciesRecognitionView.as_view(), name="plantupia-visit-identification"),
    path("library/media/<str:digest>/<int:width>.webp", BotanicalMediaView.as_view(), name="plantupia-botanical-media"),
    path("library/taxonomy/", BotanicalTaxonomyView.as_view(), name="plantupia-library-taxonomy"),
    path("library/species/", BotanicalSpeciesLibraryView.as_view(), name="plantupia-library-species"),
    path("library/species/<slug:key>/", BotanicalSpeciesLibraryDetailView.as_view(), name="plantupia-library-species-detail"),
    path("demo/access/", DemoAccessView.as_view(), name="plantupia-demo-access"),
    path("care-plans/", InspectionPlansView.as_view(), name="plantupia-inspection-plans"),
    path("care-plans/<uuid:plan_id>/actions/", InspectionActionView.as_view(), name="plantupia-inspection-action"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/inspection-photo/", InspectionPhotoView.as_view(), name="plantupia-inspection-photo"),
    path("service-requests/", ServiceRequestsView.as_view(), name="plantupia-service-requests"),
    path("service-requests/<uuid:ticket_id>/", ServiceRequestView.as_view(), name="plantupia-service-request"),
    path("commerce/qa/catalog/", QACommerceCatalogView.as_view(), name="plantupia-commerce-qa-catalog"),
    path("commerce/qa/business/rfqs/", QACommerceRFQsView.as_view(), name="plantupia-commerce-b2b-qa-rfqs"),
    path("commerce/qa/business/rfqs/<uuid:rfq_id>/accept/", QACommerceRFQAcceptView.as_view(), name="plantupia-commerce-b2b-qa-accept"),
    path("commerce/qa/requests/", QACommerceRequestsView.as_view(), name="plantupia-commerce-qa-requests"),
    path("commerce/qa/requests/<uuid:order_id>/", QACommerceRequestView.as_view(), name="plantupia-commerce-qa-request"),
    path("commerce/qa/requests/<uuid:order_id>/actions/", QACommerceRequestActionView.as_view(), name="plantupia-commerce-qa-request-action"),
    path("catalog/", CatalogView.as_view(), name="plantupia-catalog"),
    path("catalog/<uuid:product_id>/image/", CatalogImageView.as_view(), name="plantupia-catalog-image"),
    path("cart/", CartView.as_view(), name="plantupia-cart"),
    path("demo/orders/", DemoOrdersView.as_view(), name="plantupia-demo-orders"),
    path("demo/orders/<uuid:order_id>/", DemoOrderView.as_view(), name="plantupia-demo-order"),
    path("plants/<uuid:plant_id>/care-guide/", PlantCareGuideView.as_view(), name="plantupia-care-guide"),
    path("handovers/preview/", HandoverPreviewView.as_view(), name="plantupia-handover-preview"),
    path("handovers/claim/", HandoverClaimView.as_view(), name="plantupia-handover-claim"),
    path("plants/<uuid:plant_id>/event-submissions/", PlantEventSubmissionsView.as_view(), name="plantupia-event-submissions"),
    path("plants/<uuid:plant_id>/question-submissions/", PlantQuestionSubmissionsView.as_view(), name="plantupia-question-submissions"),
    path("spaces/", SpacesView.as_view(), name="plantupia-spaces"),
    path("spaces/<uuid:space_id>/", SpaceDetailView.as_view(), name="plantupia-space-detail"),
    path("plants/", PlantsView.as_view(), name="plantupia-plants"),
    path("plants/<uuid:plant_id>/", PlantDetailView.as_view(), name="plantupia-plant-detail"),
    path("plants/<uuid:plant_id>/relocate/", PlantRelocationView.as_view(), name="plantupia-plant-relocate"),
    path("plants/<uuid:plant_id>/cover/", PlantCoverPhotoView.as_view(), name="plantupia-plant-cover"),
    path("plants/<uuid:plant_id>/events/", PlantEventsView.as_view(), name="plantupia-events"),
    path("plants/<uuid:plant_id>/events/<uuid:event_id>/follow-up/", PlantFollowUpDateView.as_view(), name="plantupia-follow-up-date"),
    path("plants/<uuid:plant_id>/nickname/", PlantNicknameView.as_view(), name="plantupia-nickname"),
    path("plants/<uuid:plant_id>/questions/", PlantQuestionsView.as_view(), name="plantupia-questions"),
    path("plants/<uuid:plant_id>/questions/<uuid:discussion_id>/resolve/", PlantQuestionResolveView.as_view(), name="plantupia-resolve"),
    path("circle/", PlantCircleView.as_view(), name="plantupia-circle"),
    path("assistant/ask-history/", PlantAssistantView.as_view(require_history_day=True), name="plantupia-assistant-history"),
    path("assistant/ask/", PlantAssistantView.as_view(), name="plantupia-assistant-ask"),
]
